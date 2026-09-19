package com.example.robot.tool;

import com.example.robot.ms.FeignResp;
import com.example.robot.ms.OrderClient;
import com.example.robot.ms.OrderDetailDto;
import com.example.robot.ms.OrderItemDto;
import com.example.robot.ms.OrderSearchDto;
import com.example.robot.ms.ProductClient;
import com.example.robot.ms.ProductDto;
import com.example.robot.ms.StockClient;
import com.example.robot.ms.StockDto;
import com.example.robot.service.SessionContext;
import com.example.robot.service.SessionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 商品类 Skill:查单款商品的实时价格/在售/库存状态,以及按需求推荐商品。
 *
 * <p>字段口径(踩过坑,务必分清):</p>
 * <ul>
 *   <li>product.num = <b>销量</b>(商城前端就渲染成「已售 N」),<b>不是库存</b>;
 *       早期版本把它标成「库存/活动量」,模型据此报出的库存全是错的。</li>
 *   <li>真实库存在 stock 表,由 seckill-stock 持有 → 经 {@link StockClient} 取。</li>
 *   <li>对外<b>只输出三档库存状态</b>(充足/预警/缺货),不输出任何库存数字。</li>
 * </ul>
 *
 * <p>A2 起商品数据经 {@link ProductClient} Feign 调 seckill-product internal 只读端点;
 * 命中后回写会话记忆 lastProductName(A1)。
 * 对外描述与使用指南由 classpath:skills/*.md 外置覆盖,免改代码即可调优。</p>
 */
@Component
public class ProductTool {

    private static final Logger log = LoggerFactory.getLogger(ProductTool.class);

    /** 库存充足阈值:超过这个数按「充足」报,否则 1..1000 为「预警」。 */
    private static final int STOCK_PLENTY_THRESHOLD = 1000;

    /** 库存服务不可用时给模型的答复,禁止模型自行编造数字。 */
    private static final String STOCK_UNKNOWN = "暂不可用";

    /** 推荐默认返回条数(服务端上限 10)。 */
    private static final int DEFAULT_RECOMMEND_LIMIT = 5;

    private final ProductClient productClient;
    private final StockClient stockClient;
    private final OrderClient orderClient;
    private final SessionService sessionService;
    private final SessionContext sessionContext;

    public ProductTool(ProductClient productClient, StockClient stockClient, OrderClient orderClient,
                       SessionService sessionService, SessionContext sessionContext) {
        this.productClient = productClient;
        this.stockClient = stockClient;
        this.orderClient = orderClient;
        this.sessionService = sessionService;
        this.sessionContext = sessionContext;
    }

    /**
     * 按商品名称查询实时商品信息(价格/秒杀价/在售状态/库存状态)。
     */
    @Tool(description = "按商品名称查询单款商品的实时信息(售价/秒杀价/在售状态/库存状态)。用户询问某款具体商品"
            + "多少钱、有没有货、什么配置时调用;名称支持模糊匹配。用户表达的是需求/预算/用途、要你『推荐』时,"
            + "不要用本工具,改用 recommendProducts。")
    public String queryProductByName(@ToolParam(description = "商品名称,如:华为 Mate 70、iPhone 16") String productName,
                                     ToolContext toolContext) {
        String kw = productName == null ? null : productName.trim();
        if (kw == null || kw.isBlank()) {
            return "请提供商品名称,我再帮您查询。";
        }
        try {
            FeignResp<List<ProductDto>> resp = productClient.search(kw);
            List<ProductDto> rows = (resp == null || !resp.ok()) ? null : resp.data();
            if (rows == null || rows.isEmpty()) {
                return "未找到名为「" + kw + "」的在售商品,请让用户确认名称或给出更完整的关键词。";
            }
            StringBuilder sb = new StringBuilder("找到的在售商品:\n");
            ProductDto first = rows.get(0);
            for (ProductDto p : rows) {
                sb.append("- ").append(p.productName())
                        .append(" | 售价 ¥").append(p.price());
                if (isSeckill(p)) {
                    sb.append(" | 秒杀价 ¥").append(p.seckillPrice());
                }
                // num 是销量(前端「已售」),必须标成已售,不能当库存
                if (p.num() != null) {
                    sb.append(" | 已售 ").append(p.num()).append(" 件");
                }
                sb.append(" | 库存状态:").append(stockState(p));
                sb.append('\n');
            }
            sb.append("说明:库存状态只有 充足/预警/缺货 三档,没有具体数字;「已售 N 件」是历史销量,不是库存。");

            // A1: 命中真实商品 → 记住商品名,后续"它/这款"免重复输入
            String sid = ToolSupport.sessionId(toolContext, sessionContext);
            if (sid != null && first.productName() != null) {
                sessionService.remember(sid, "lastProductName", first.productName());
            }
            return sb.toString();
        } catch (Exception e) {
            log.error("[tool] 商品微服务调用失败 keyword={} : {}", kw, e.toString(), e);
            return "商品服务暂时不可用,请稍后再试,或让我为您转人工客服。";
        }
    }

    /**
     * 按用户需求推荐商品:关键词(商品名/品牌/描述/分类名)+ 预算区间,并附带该用户的历史购买偏好。
     *
     * <p>刻意<b>不查库存</b>:{@link #stockState} 对每个商品单独发一次 Feign 调用(串行),
     * 推荐 10 个商品就是 10 次阻塞 HTTP,配合 SSE 的 120s 超时能把整条流拖垮。
     * 推荐场景关心「合不合适」,库存请让用户对具体某一款再问一次。</p>
     */
    @Tool(description = "根据用户的需求/预算推荐在售商品,并参考该用户的历史购买偏好。用户说『我想买个…』"
            + "『有什么推荐的』『预算 N 以内买个…』『想换个…』时调用。查某一款具体商品的参数/库存请用 queryProductByName。")
    public String recommendProducts(@ToolParam(description = "需求关键词,如 耳机、降噪、手机、显示器;用户只给了预算没给品类就不传", required = false) String keyword,
                                    @ToolParam(description = "预算下限(元);用户没提就不传", required = false) BigDecimal minPrice,
                                    @ToolParam(description = "预算上限(元);用户说『预算 500 以内』就传 500", required = false) BigDecimal maxPrice,
                                    @ToolParam(description = "最多推荐几款,默认 5", required = false) Integer limit,
                                    ToolContext toolContext) {
        String kw = blankToNull(keyword);
        int size = (limit == null || limit < 1) ? DEFAULT_RECOMMEND_LIMIT : Math.min(limit, 10);
        try {
            FeignResp<List<ProductDto>> resp = productClient.recommend(kw, minPrice, maxPrice, size);
            List<ProductDto> rows = (resp == null || !resp.ok()) ? null : resp.data();

            StringBuilder sb = new StringBuilder();
            // 历史购买偏好(未登录/无订单时该行为空):让推荐能结合「他买过什么」,而不只是当次关键词
            String preference = recentPurchaseHint(toolContext);
            if (preference != null) {
                sb.append(preference).append('\n');
            }

            if (rows == null || rows.isEmpty()) {
                sb.append("没有找到符合条件的在售商品");
                if (kw != null) {
                    sb.append("(关键词「").append(kw).append("」");
                    if (maxPrice != null) {
                        sb.append("、预算 ¥").append(maxPrice.toPlainString()).append(" 以内");
                    }
                    sb.append(")");
                }
                sb.append("。请如实告知用户,并建议放宽预算或换个说法;不要编造商品。");
                return sb.toString();
            }

            sb.append("候选商品(按销量排序,共 ").append(rows.size()).append(" 款):\n");
            for (ProductDto p : rows) {
                sb.append("- ").append(p.productName());
                if (p.brand() != null && !p.brand().isBlank()) {
                    sb.append("(").append(p.brand()).append(")");
                }
                sb.append(" | 售价 ¥").append(p.price());
                if (isSeckill(p)) {
                    sb.append(" | 秒杀价 ¥").append(p.seckillPrice()).append("(优先报这个)");
                }
                if (p.num() != null) {
                    sb.append(" | 已售 ").append(p.num()).append(" 件");
                }
                if (p.description() != null && !p.description().isBlank()) {
                    sb.append(" | 简介:").append(p.description());
                }
                sb.append('\n');
            }
            sb.append("说明:这里没有查实时库存(要用户对某一款具体问『还有货吗』时再查);"
                    + "「已售 N 件」是历史销量,不是库存。推荐时请结合用户的需求给出 2-3 款并说明各自适合谁,"
                    + "不要把所有候选都念一遍。");

            String sid = ToolSupport.sessionId(toolContext, sessionContext);
            if (sid != null && rows.get(0).productName() != null) {
                sessionService.remember(sid, "lastProductName", rows.get(0).productName());
            }
            return sb.toString();
        } catch (Exception e) {
            log.error("[tool] 商品推荐调用失败 keyword={} maxPrice={} : {}", kw, maxPrice, e.toString(), e);
            return "商品服务暂时不可用,请稍后再试,或让我为您转人工客服。";
        }
    }

    /**
     * 取该用户最近买过的商品名,拼成一行偏好线索;未登录/无订单/服务异常时返回 null(不阻断推荐)。
     * 复用订单模块的「按用户查订单」端点,不额外开口子。
     */
    private String recentPurchaseHint(ToolContext toolContext) {
        Long userId = ToolSupport.userId(toolContext, sessionContext);
        if (userId == null) {
            return null;
        }
        try {
            FeignResp<OrderSearchDto> resp =
                    orderClient.listByUser(userId, null, null, null, null, OrderTool.PREFERENCE_ORDER_LIMIT);
            if (resp == null || !resp.ok() || resp.data() == null || resp.data().orders() == null) {
                return null;
            }
            Set<String> names = new LinkedHashSet<>();
            for (OrderDetailDto o : resp.data().orders()) {
                if (o.items() == null) {
                    continue;
                }
                for (OrderItemDto it : o.items()) {
                    if (it.productName() != null && !it.productName().isBlank()) {
                        names.add(it.productName());
                    }
                }
            }
            if (names.isEmpty()) {
                return null;
            }
            return "该用户历史购买(仅作偏好参考,不要生硬复述):" + String.join("、", new ArrayList<>(names));
        } catch (Exception e) {
            log.warn("[tool] 读取历史购买偏好失败 userId={} : {}", userId, e.toString());
            return null;
        }
    }

    private static boolean isSeckill(ProductDto p) {
        BigDecimal sp = p.seckillPrice();
        return sp != null && sp.signum() > 0;
    }

    /**
     * 取该商品的库存状态(三档)。秒杀商品看秒杀配额,普通商品看总库存——用户下单走哪条链路,
     * 就看哪个口径的可购性;两者都取不到时如实回「暂不可用」,绝不拿销量顶上。
     */
    private String stockState(ProductDto p) {
        if (p.id() == null) {
            return STOCK_UNKNOWN;
        }
        Integer available;
        try {
            FeignResp<StockDto> resp = stockClient.getStock(p.id());
            StockDto stock = (resp == null || !resp.ok()) ? null : resp.data();
            if (stock == null) {
                return STOCK_UNKNOWN;
            }
            available = isSeckill(p) ? stock.seckillStock() : stock.stockNum();
        } catch (Exception e) {
            log.warn("[tool] 库存服务调用失败 productId={} : {}", p.id(), e.toString());
            return STOCK_UNKNOWN;
        }
        return stateOf(available);
    }

    /** 库存量 → 三档状态。null/<=0 视为缺货。 */
    private static String stateOf(Integer available) {
        if (available == null || available <= 0) {
            return "缺货";
        }
        return available > STOCK_PLENTY_THRESHOLD ? "充足" : "预警";
    }

    private static String blankToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}

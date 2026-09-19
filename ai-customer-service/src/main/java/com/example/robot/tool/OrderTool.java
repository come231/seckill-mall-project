package com.example.robot.tool;

import com.example.robot.ms.FeignResp;
import com.example.robot.ms.OrderClient;
import com.example.robot.ms.OrderDetailDto;
import com.example.robot.ms.OrderItemDto;
import com.example.robot.ms.OrderSearchDto;
import com.example.robot.service.SessionContext;
import com.example.robot.service.SessionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * 订单类 Skill:查「本账户的订单」不再需要订单号。
 *
 * <p>两个工具分工:</p>
 * <ul>
 *   <li>{@link #queryMyOrders} —— <b>主入口</b>。用户没报订单号时(绝大多数情况)用它,支持商品名模糊、
 *       下单时间区间、状态过滤。订单号难记、且用户在「我的订单」页本来就能看到,
 *       所以「能自己查到订单号的人不会来问客服」——反过来要求机器人必须能免订单号查。</li>
 *   <li>{@link #queryOrderByOrderNo} —— 仅在用户主动报出订单号时用。</li>
 * </ul>
 *
 * <p>数据源是 {@link OrderClient} Feign 调 seckill-order 的 internal 只读端点,不直连业务表。</p>
 *
 * <p><b>身份</b>:userId 从请求上下文取({@link ToolSupport#userId}),<b>不是</b>工具参数——
 * 模型无法选择查谁的订单。</p>
 *
 * <p>对外描述与使用指南由 classpath:skills/*.md 外置覆盖,免改代码即可调优。</p>
 */
@Component
public class OrderTool {

    private static final Logger log = LoggerFactory.getLogger(OrderTool.class);

    /** 单次最多列几单(服务端上限 20);列太多会把上下文和聊天界面都撑爆。 */
    private static final int DEFAULT_LIST_LIMIT = 10;

    /** 拼历史购买偏好时取最近几单(供 ProductTool 复用)。 */
    static final int PREFERENCE_ORDER_LIMIT = 5;

    private final OrderClient orderClient;
    private final SessionService sessionService;
    private final SessionContext sessionContext;

    public OrderTool(OrderClient orderClient, SessionService sessionService, SessionContext sessionContext) {
        this.orderClient = orderClient;
        this.sessionService = sessionService;
        this.sessionContext = sessionContext;
    }

    /** 未识别到登录用户时的统一话术:引导登录,而不是索要订单号。 */
    private static final String NEED_LOGIN =
            "当前未识别到登录用户,无法查询订单。请提示用户先在商城登录(登录后若仍查不到,刷新页面即可),"
                    + "不要向用户索要订单号。";

    /** 订单状态编码说明:见 mall-seckill order.STATUS(0待支付 1已支付 2取消 3完成)。 */
    private static String orderStatusText(int s) {
        return switch (s) {
            case -1 -> "订单创建中(待确认)";
            case 0 -> "待支付(请尽快完成付款)";
            case 1 -> "已支付(仓库备货/发货处理中)";
            case 2 -> "已取消";
            case 3 -> "已完成(交易成功,货物通常已送达/可确认收货)";
            default -> "未知状态(" + s + ")";
        };
    }

    /**
     * 查当前登录用户的订单列表(免订单号)。
     *
     * @param productKeyword 商品名关键词,如「手机」「耳机」(可空)
     * @param dateFrom       下单时间起 yyyy-MM-dd(可空)
     * @param dateTo         下单时间止 yyyy-MM-dd(可空,含当天)
     * @param status         订单状态:0待支付 1已支付 2已取消 3已完成(可空)
     * @param limit          最多几单(可空,默认 10)
     */
    @Tool(description = "查询当前登录用户自己的订单列表,不需要订单号。用户问『我的订单』『我买的东西到哪了』"
            + "『最近买了什么』『上周/这个月买的东西』『花了多少钱』时调用。支持按商品名模糊、按下单时间区间、按状态过滤。")
    public String queryMyOrders(@ToolParam(description = "商品名称关键词,如 手机、耳机;用户没提具体商品就不传", required = false) String productKeyword,
                                @ToolParam(description = "下单时间起,格式 yyyy-MM-dd;用户说『上周/这个月』等相对时间时,按系统提示里的【当前时间】换算好再传", required = false) String dateFrom,
                                @ToolParam(description = "下单时间止,格式 yyyy-MM-dd(含当天);只查某一天时与 dateFrom 传同一天", required = false) String dateTo,
                                @ToolParam(description = "订单状态:0待支付 1已支付 2已取消 3已完成;用户没指定状态就不传", required = false) Integer status,
                                @ToolParam(description = "最多返回几单,默认 10;用户说『所有订单』时可适当加大到 20", required = false) Integer limit,
                                ToolContext toolContext) {
        Long userId = ToolSupport.userId(toolContext, sessionContext);
        if (userId == null) {
            return NEED_LOGIN;
        }
        String keyword = blankToNull(productKeyword);
        String from = blankToNull(dateFrom);
        String to = blankToNull(dateTo);
        int size = (limit == null || limit < 1) ? DEFAULT_LIST_LIMIT : Math.min(limit, 20);
        try {
            FeignResp<OrderSearchDto> resp =
                    orderClient.listByUser(userId, keyword, from, to, status, size);
            if (resp == null || !resp.ok() || resp.data() == null) {
                log.warn("[tool] 订单列表返回异常 userId={} resp={}", userId, resp == null ? null : resp.msg());
                return "订单服务返回异常,请稍后再试,或让我为您转人工客服。";
            }
            OrderSearchDto data = resp.data();
            List<OrderDetailDto> orders = data.orders();
            long total = data.total() == null ? 0L : data.total();
            String filterDesc = filterDesc(keyword, from, to, status);

            if (orders == null || orders.isEmpty()) {
                StringBuilder miss = new StringBuilder("没有查到" + filterDesc + "的订单。");
                if (keyword != null) {
                    // 关键词是按 order_item.product_name 快照模糊匹配的,而库里存的是「Apple iPhone 16」这种型号名,
                    // 用户说的却是品类词(「我买的那台手机」)。全库无品类词 → 直接回「您没买过」是错的,
                    // 而且模型据此编不出正确答案。这里把该账户最近真买过的商品名回给模型,让它反问一句就能补救。
                    String hint = recentProductNames(userId);
                    if (hint != null) {
                        miss.append("⚠️ 但该账户近期确实有订单,买过的商品是:").append(hint)
                                .append("。用户说的品类词可能没出现在商品名里(如库里叫「Apple iPhone 16」而用户说「手机」)。")
                                .append("请用这些真实商品名向用户确认是哪一笔,确认后再用 queryMyOrders 传具体商品名重查,"
                                        + "或直接按时间/状态查;不要因此告诉用户「没买过」。");
                        return miss.toString();
                    }
                }
                miss.append("请如实告知用户;若用户坚持有,提示订单号可能属于其它账号,或建议转人工核实。不要凭空编造订单。");
                return miss.toString();
            }

            StringBuilder sb = new StringBuilder();
            sb.append("共查到").append(filterDesc).append("的订单 ").append(total).append(" 单");
            if (total > orders.size()) {
                sb.append("(下面只列出最近的 ").append(orders.size()).append(" 单)");
            }
            sb.append("。\n");
            sb.append("其中未取消订单的金额合计:¥").append(nvl(data.totalAmount())).append('\n');
            for (OrderDetailDto o : orders) {
                appendOrder(sb, o);
            }
            if (keyword != null) {
                sb.append("说明:按商品名筛选是按订单里是否含该商品,命中的订单会连同一单里的其它商品一起列出,"
                        + "所以「N 单」不等于「买过 N 次」。\n");
            }
            sb.append("回答时请列出订单号,方便用户后续指代或截图;不要在状态之外脑补物流轨迹。");

            // A1: 记住最近一单,后续「上面那单/它」免重复报号
            String sid = ToolSupport.sessionId(toolContext, sessionContext);
            if (sid != null && orders.get(0).orderNo() != null) {
                sessionService.remember(sid, "lastOrderNo", orders.get(0).orderNo());
            }
            return sb.toString();
        } catch (Exception e) {
            log.error("[tool] 订单列表调用失败 userId={} : {}", userId, e.toString(), e);
            return "订单服务暂时不可用,请稍后再试,或让我为您转人工客服。";
        }
    }

    /**
     * 按订单号查询订单实时状态与商品明细(经订单微服务)。
     * sessionId 取自 ToolContext/线程本地,命中后回写会话记忆 lastOrderNo。
     */
    @Tool(description = "按订单号查询订单的实时状态与商品明细。仅在用户主动报出订单号时才调用;"
            + "用户没给订单号时不要调用本工具,改用 queryMyOrders。")
    public String queryOrderByOrderNo(@ToolParam(description = "订单号,形如 ORD 开头的字符串") String orderNo,
                                      ToolContext toolContext) {
        String no = orderNo == null ? null : orderNo.trim();
        if (no == null || no.isBlank()) {
            return "请提供订单号,我再帮您查询。";
        }
        // 带上当前登录用户:服务端会校验归属,避免用别人的订单号查到明细
        Long userId = ToolSupport.userId(toolContext, sessionContext);
        try {
            FeignResp<OrderDetailDto> resp = orderClient.detailByOrderNo(no, userId);
            if (resp == null || !resp.ok() || resp.data() == null) {
                log.info("[tool] 订单未找到或归属不符: orderNo={} userId={}", no, userId);
                if (userId == null) {
                    return "没有查询到订单号为 " + no + " 的订单。当前未识别到登录用户,请提示用户先登录后再查;"
                            + "不要在未登录状态下透露任何订单信息。";
                }
                return "没有查询到订单号为 " + no + " 的订单(也可能该订单不属于当前登录账号)。"
                        + "请用户核对订单号,若确实是本人订单可让我转人工核实。";
            }
            OrderDetailDto o = resp.data();
            int st = o.status() == null ? 0 : o.status();

            StringBuilder sb = new StringBuilder();
            sb.append("订单 ").append(o.orderNo())
                    .append(" 当前状态:").append(orderStatusText(st)).append('\n');
            sb.append("下单时间:").append(o.createTime() == null ? "" : o.createTime()).append('\n');
            if (o.payTime() != null && !o.payTime().isBlank()) {
                sb.append("支付时间:").append(o.payTime()).append('\n');
            }
            if (o.totalAmount() != null) {
                sb.append("订单金额:¥").append(o.totalAmount()).append('\n');
            }
            sb.append("商品明细:\n");
            appendItems(sb, o);

            // A1: 命中真实订单 → 记住 orderNo,后续指代免重复报号
            String sid = ToolSupport.sessionId(toolContext, sessionContext);
            if (sid != null) {
                sessionService.remember(sid, "lastOrderNo", no);
            }
            return sb.toString();
        } catch (Exception e) {
            log.error("[tool] 订单微服务调用失败 orderNo={} : {}", no, e.toString(), e);
            return "订单服务暂时不可用,请稍后再试,或让我为您转人工客服。";
        }
    }

    // ---------------- 内部拼装 ----------------

    /**
     * 该账户最近买过的商品名(去重、最多 8 个),用于关键词零命中时让模型反问确认。
     *
     * <p>刻意不带任何筛选条件:目的是告诉模型「这个账户到底买过什么」。
     * 任何异常都吞掉返回 null —— 这只是个补救提示,不能因为它把主回答变成报错。</p>
     */
    private String recentProductNames(Long userId) {
        try {
            FeignResp<OrderSearchDto> resp =
                    orderClient.listByUser(userId, null, null, null, null, PREFERENCE_ORDER_LIMIT);
            if (resp == null || !resp.ok() || resp.data() == null || resp.data().orders() == null) {
                return null;
            }
            java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
            for (OrderDetailDto o : resp.data().orders()) {
                if (o.items() == null) {
                    continue;
                }
                for (OrderItemDto it : o.items()) {
                    if (it.productName() != null && !it.productName().isBlank()) {
                        names.add(it.productName());
                    }
                    if (names.size() >= 8) {
                        break;
                    }
                }
                if (names.size() >= 8) {
                    break;
                }
            }
            return names.isEmpty() ? null : String.join("、", names);
        } catch (Exception e) {
            log.debug("[tool] 取近期商品名失败(忽略) userId={} : {}", userId, e.toString());
            return null;
        }
    }

    /** 单条订单的一行摘要 + 明细(免订单号列表与按订单号查询共用同一套口径)。 */
    private static void appendOrder(StringBuilder sb, OrderDetailDto o) {
        int st = o.status() == null ? 0 : o.status();
        sb.append("- ").append(o.orderNo())
                .append(" | ").append(orderStatusText(st))
                .append(" | 下单 ").append(o.createTime() == null ? "未知" : o.createTime())
                .append(" | 金额 ¥").append(nvl(o.totalAmount()))
                .append('\n');
        appendItems(sb, o);
    }

    private static void appendItems(StringBuilder sb, OrderDetailDto o) {
        if (o.items() == null || o.items().isEmpty()) {
            sb.append("    (无明细)\n");
            return;
        }
        for (OrderItemDto it : o.items()) {
            BigDecimal unit = (it.seckillPrice() != null && it.seckillPrice().signum() > 0)
                    ? it.seckillPrice() : it.productPrice();
            sb.append("    ").append(it.productName())
                    .append(" × ").append(it.buyNum() == null ? 0 : it.buyNum());
            if (unit != null) {
                sb.append("(单价 ¥").append(unit).append(")");
            }
            sb.append('\n');
        }
    }

    /** 把筛选条件描述成人话,便于模型在回答里交代「查的是什么范围」。 */
    private static String filterDesc(String keyword, String from, String to, Integer status) {
        StringBuilder d = new StringBuilder();
        if (keyword != null) {
            d.append("含「").append(keyword).append("」");
        }
        if (from != null || to != null) {
            if (d.length() > 0) {
                d.append("、");
            }
            d.append("下单时间 ");
            d.append(from == null ? "不限" : from).append(" 至 ").append(to == null ? "不限" : to);
        }
        if (status != null) {
            if (d.length() > 0) {
                d.append("、");
            }
            d.append("状态为「").append(orderStatusText(status)).append("」");
        }
        return d.length() == 0 ? "" : d.toString();
    }

    private static String nvl(BigDecimal v) {
        return v == null ? "0" : v.toPlainString();
    }

    private static String blankToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}

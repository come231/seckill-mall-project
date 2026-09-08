package com.example.robot.tool;

import com.example.robot.service.SessionContext;
import com.example.robot.service.SessionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 客服可调用的业务工具(D3, Function Calling)。
 * 数据源:直连复用 mall-seckill 老库,只读查询,不做写、不加事务(避免影响秒杀主链路)。
 */
@Component
public class CustomerTools {

    private static final Logger log = LoggerFactory.getLogger(CustomerTools.class);

    private final JdbcTemplate jdbc;
    private final SessionContext sessionContext;
    private final SessionService sessionService;

    public CustomerTools(JdbcTemplate jdbc, SessionContext sessionContext, SessionService sessionService) {
        this.jdbc = jdbc;
        this.sessionContext = sessionContext;
        this.sessionService = sessionService;
    }

    /** 订单状态编码说明:见 mall-seckill order.STATUS(-1创建中 0待支付 1已支付 2取消 3完成)。 */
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
     * 按订单号查询订单实时状态与商品明细。
     */
    @Tool(description = "按订单号查询订单的实时状态与商品明细。用户报出订单号询问进度/到哪了/是否发货/多少钱时调用。演示库无物流轨迹,以订单状态为准。")
    public String queryOrderByOrderNo(@ToolParam(description = "订单号,形如 ORD 开头的字符串") String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            return "请提供订单号。";
        }
        String no = orderNo.trim();
        List<Map<String, Object>> orders = jdbc.queryForList(
                "SELECT order_no AS no, user_id AS uid, total_amount AS total, STATUS AS status, "
                        + "pay_time AS payTime, create_time AS createTime FROM `order` WHERE order_no = ?", no);
        if (orders.isEmpty()) {
            log.info("[tool] 订单未找到: {}", no);
            return "没有查询到订单号为 " + no + " 的订单,请用户核对订单号,或提示可能是系统外的订单。";
        }
        Map<String, Object> o = orders.get(0);
        int st = o.get("status") == null ? 0 : ((Number) o.get("status")).intValue();

        List<Map<String, Object>> items = jdbc.queryForList(
                "SELECT product_name AS name, product_price AS price, seckill_price AS sp, "
                        + "buy_num AS num, total_amount AS total FROM order_item WHERE order_no = ? ORDER BY id", no);

        StringBuilder sb = new StringBuilder();
        sb.append("订单 ").append(o.get("no"))
                .append(" 当前状态:").append(orderStatusText(st)).append('\n');
        sb.append("下单时间:").append(o.get("createTime")).append('\n');
        if (o.get("payTime") != null && !String.valueOf(o.get("payTime")).isBlank()) {
            sb.append("支付时间:").append(o.get("payTime")).append('\n');
        }
        sb.append("订单金额:¥").append(o.get("total")).append('\n');
        sb.append("商品明细:\n");
        for (Map<String, Object> it : items) {
            sb.append("- ").append(it.get("name"))
                    .append(" × ").append(it.get("num"))
                    .append("(单价 ¥").append(it.get("sp") != null && ((Number) it.get("sp")).doubleValue() > 0
                            ? it.get("sp") : it.get("price"))
                    .append(")").append('\n');
        }
        return sb.toString();
    }

    /**
     * 按商品名称查询实时商品信息(价格/秒杀价/状态)。
     */
    @Tool(description = "按商品名称查询商品实时信息(售价/秒杀价/在售状态/库存)。用户询问某商品多少钱、有没有货、什么配置时调用;名称支持模糊匹配。")
    public String queryProductByName(@ToolParam(description = "商品名称,如:华为 Mate 70、iPhone 16") String productName) {
        if (productName == null || productName.isBlank()) {
            return "请提供商品名称。";
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT product_name AS name, brand, price, seckill_price AS sp, num, STATUS AS st "
                        + "FROM product WHERE STATUS = 1 AND product_name LIKE CONCAT('%', ?, '%') LIMIT 5",
                productName.trim());
        if (rows.isEmpty()) {
            return "未找到名为「" + productName + "」的在售商品,请让用户确认名称或给出更完整的关键词。";
        }
        StringBuilder sb = new StringBuilder("找到的在售商品:\n");
        for (Map<String, Object> r : rows) {
            sb.append("- ").append(r.get("name"))
                    .append(" | 售价 ¥").append(r.get("price"));
            Object sp = r.get("sp");
            if (sp != null && ((Number) sp).doubleValue() > 0) {
                sb.append(" | 秒杀价 ¥").append(sp);
            }
            Object num = r.get("num");
            if (num != null) {
                sb.append(" | 库存/活动量 ").append(num);
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /**
     * 用户明确要转人工时标记当前会话。
     * sessionId 优先取自 {@link ToolContext}(D4 流式接口经 toolContext 注入,跨线程可靠),
     * 为空则回落 SessionContext 线程本地(阻塞接口路径)。
     */
    @Tool(description = "用户明确表示要转人工客服/找真人/投诉/不想和机器人沟通时调用,用于把当前会话标记为已转人工并记录原因。")
    public String transferToHuman(@ToolParam(description = "用户转人工的原因,如:投诉物流慢", required = false) String reason,
                                  ToolContext toolContext) {
        String sessionId = null;
        if (toolContext != null && toolContext.getContext() != null) {
            Object sid = toolContext.getContext().get("sessionId");
            if (sid != null) {
                sessionId = String.valueOf(sid);
            }
        }
        if (sessionId == null || sessionId.isBlank()) {
            sessionId = sessionContext.current();
        }
        if (sessionId == null || sessionId.isBlank()) {
            return "暂未识别到会话,无法标记转人工,请让用户重试或提供订单号。";
        }
        String r = (reason == null || reason.isBlank()) ? "用户要求转人工" : reason.trim();
        sessionService.markTransferred(sessionId, r);
        log.info("[tool] 会话标记转人工 sessionId={} reason={}", sessionId, r);
        return "已为您转接人工客服。人工客服会在稍后接入,请保持在线;如需尽快处理,可留下手机号或订单号(客服热线 400-800-8888)。";
    }
}

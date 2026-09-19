package com.seckill.order.vo;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 按用户检索订单的结果(客服机器人等只读调用)。
 *
 * <p>注意 Java 11:本模块编译级别是 11,不能用 record,故与 {@link OrderVO} 一样用 Lombok @Data。</p>
 *
 * <p>{@code total} / {@code totalAmount} 的口径与 {@code orders} <b>完全一致</b>(同一次筛选、同样排除已取消),
 * 否则会出现「合计 5999,下面列的单子加起来对不上」这种客服话术级事故。</p>
 */
@Data
public class OrderSearchVO implements Serializable {

    /** 已取消:不计入金额合计。 */
    private static final int STATUS_CANCELLED = 2;

    /** 符合筛选条件的订单总数(不受 limit 限制)。 */
    private long total;

    /** 符合筛选条件、且未取消的订单金额合计;无命中时为 0。 */
    private BigDecimal totalAmount = BigDecimal.ZERO;

    /** 最多 limit 条订单(含明细),按下单时间倒序。 */
    private List<OrderVO> orders = new ArrayList<>();

    /** 空结果(未登录 / 无命中 / 关键词探不到任何订单)。 */
    public static OrderSearchVO empty() {
        return new OrderSearchVO();
    }

    /** 该状态的订单是否计入金额合计(已取消不计)。 */
    public static boolean countedInAmount(Integer status) {
        return status == null || status != STATUS_CANCELLED;
    }
}

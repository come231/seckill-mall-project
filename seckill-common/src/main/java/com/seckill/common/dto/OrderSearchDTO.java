package com.seckill.common.dto;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 按用户检索订单的结果(对应 seckill-order 的 OrderSearchVO),供客服机器人等只读 RPC 调用。
 *
 * <p>{@code total} / {@code totalAmount} 的口径与 {@code orders} <b>完全一致</b>(同一次筛选、
 * 同样排除已取消),否则会出现「合计 5999,下面列的单子加起来对不上」这种客服话术级事故。
 * 话术里要说清「共 N 单,其中未取消的合计 ¥X」。</p>
 */
@Data
public class OrderSearchDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 符合筛选条件的订单总数(不受 limit 限制)。 */
    private Long total;

    /** 符合筛选条件、且未取消的订单金额合计;无命中时为 0。 */
    private BigDecimal totalAmount = BigDecimal.ZERO;

    /** 最多 limit 条订单(含明细),按下单时间倒序。 */
    private List<OrderDetailDTO> orders = new ArrayList<>();
}

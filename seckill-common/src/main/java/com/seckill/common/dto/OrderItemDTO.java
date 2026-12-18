package com.seckill.common.dto;

import java.io.Serializable;
import java.math.BigDecimal;
import lombok.Data;

/**
 * 订单明细投影(OrderVO.items 元素),供客服机器人等只读 RPC 调用。
 *
 * <p>字段与 {@code order_item} 表同名同义,故可直接用 {@code BeanConvertUtils.convert} 转换。</p>
 */
@Data
public class OrderItemDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String productName;
    private BigDecimal productPrice;
    private BigDecimal seckillPrice;
    private Integer buyNum;
    private BigDecimal totalAmount;
}

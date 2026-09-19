package com.example.robot.ms;

import java.math.BigDecimal;

/**
 * seckill-order order_item 明细投影(OrderVO.items 元素)。
 */
public record OrderItemDto(String productName, BigDecimal productPrice, BigDecimal seckillPrice,
                           Integer buyNum, BigDecimal totalAmount) {
}

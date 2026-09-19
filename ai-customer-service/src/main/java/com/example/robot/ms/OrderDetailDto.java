package com.example.robot.ms;

import java.math.BigDecimal;
import java.util.List;

/**
 * seckill-order OrderVO 的投影:订单主表 + 明细。多余字段(updateTime/orderId 等)由 Jackson 忽略。
 */
public record OrderDetailDto(Long id, String orderNo, Long userId, BigDecimal totalAmount,
                             Integer status, String payTime, String createTime,
                             List<OrderItemDto> items) {
}

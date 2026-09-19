package com.example.robot.ms;

import java.math.BigDecimal;
import java.util.List;

/**
 * seckill-order OrderSearchVO 的投影:命中总数 + 金额合计 + 订单列表。
 *
 * <p>{@code totalAmount} 的口径与 {@code orders} 一致:只统计<b>未取消</b>的订单
 * (服务端口径见 OrderSearchVO)。话术里要说清「共 N 单,其中未取消的合计 ¥X」,
 * 不要把合计说成「一共花了」——列表里可能含已取消的单。</p>
 */
public record OrderSearchDto(Long total, BigDecimal totalAmount, List<OrderDetailDto> orders) {
}

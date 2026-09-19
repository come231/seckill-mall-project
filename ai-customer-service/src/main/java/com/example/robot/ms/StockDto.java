package com.example.robot.ms;

/**
 * 库存投影(seckill-stock /stock/internal/{productId} 的子集)。
 * 注意:库存在 stock 表,product 表的 num 是销量,两者不可混用。
 *
 * @param stockNum     总库存
 * @param seckillStock 秒杀配额
 */
public record StockDto(Long productId, Integer stockNum, Integer seckillStock) {
}

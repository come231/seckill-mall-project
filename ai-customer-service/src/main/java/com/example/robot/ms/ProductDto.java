package com.example.robot.ms;

import java.math.BigDecimal;

/**
 * 商品投影(seckill-product Product 实体 JSON 的子集):价格/秒杀价/销量/品牌/介绍等。
 *
 * <p>注意 {@code num} 的口径:它是<b>销量</b>(商城前端渲染成「已售 N」),不是库存。
 * 库存只存在于 stock 表,要用 {@link StockClient} 查。</p>
 */
public record ProductDto(Long id, String productName, String brand, BigDecimal price,
                         BigDecimal seckillPrice, Integer num, Integer status, String description) {
}

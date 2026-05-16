package com.seckill.stock.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.seckill.stock.entity.Stock;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface StockMapper extends BaseMapper<Stock> {

    // 乐观锁扣减库存
    @Update("update stock set stock_num = stock_num - #{count}, version = version + 1 "
        + "where product_id = #{productId} and stock_num >= #{count} and version = #{version}")
    int deductStock(
        @Param("productId") Long productId,
        @Param("count") Integer count,
        @Param("version") Integer version);

    // rocketMq消息队列扣减库存
    @Update("update stock set stock_num = stock_num - #{count} "
        + "where product_id = #{productId} and stock_num >= #{count} ")
    int deductStockNoVersion(@Param("productId") Long productId, @Param("count") Integer count);

    @Update("UPDATE stock \n"
        + "    SET stock_num = stock_num - #{count},\n"
        + "        seckill_stock = seckill_stock - #{count}\n"
        + "    WHERE product_id = #{productId} ")
    int deductStockAtom(@Param("productId") Long productId, @Param("count") Integer count);
}

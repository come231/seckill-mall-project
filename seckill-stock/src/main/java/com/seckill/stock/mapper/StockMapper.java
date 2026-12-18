package com.seckill.stock.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.seckill.stock.entity.Stock;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface StockMapper extends BaseMapper<Stock> {

    @Update("UPDATE stock \n"
        + "    SET stock_num = stock_num - #{count},\n"
        + "        seckill_stock = seckill_stock - #{count}\n"
        + "    WHERE product_id = #{productId} AND stock_num >= #{count} ")
    int deductStockAtom(@Param("productId") Long productId, @Param("count") Integer count);

    /** 把 {@link #deductStockAtom} 扣掉的库存加回去（订单取消释放时用）。 */
    @Update("UPDATE stock \n"
        + "    SET stock_num = stock_num + #{count},\n"
        + "        seckill_stock = seckill_stock + #{count}\n"
        + "    WHERE product_id = #{productId} ")
    int restoreAtom(@Param("productId") Long productId, @Param("count") Integer count);
}

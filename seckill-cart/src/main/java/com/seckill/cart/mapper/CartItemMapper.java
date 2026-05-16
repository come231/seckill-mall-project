package com.seckill.cart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.seckill.cart.entity.CartItem;
import org.apache.ibatis.annotations.Mapper;

/**
 * 购物车项 MyBatis-Mapper
 */
@Mapper
public interface CartItemMapper extends BaseMapper<CartItem> {
}

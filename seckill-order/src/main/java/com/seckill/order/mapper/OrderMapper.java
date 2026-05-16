package com.seckill.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.seckill.order.entity.Order;
import org.apache.ibatis.annotations.Mapper;

/**
 * 订单 Mapper
 * 继承 BaseMapper 直接拥有 CRUD
 */
@Mapper
public interface OrderMapper extends BaseMapper<Order> {

}
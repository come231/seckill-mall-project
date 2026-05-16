package com.seckill.rpc.api.order;

import com.seckill.common.core.Result;

/** 订单内部能力 Dubbo 接口（替代原 Feign，对应 /order/internal） */
public interface OrderRpcService {

    Result cancelOrderByStock(String orderNo, Long userId);

    Result getOrderByOrderNo(String orderNo);
}

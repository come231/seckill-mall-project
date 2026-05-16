package com.seckill.order.rpc;

import com.seckill.common.core.Result;
import com.seckill.order.service.OrderService;
import com.seckill.rpc.api.order.OrderRpcService;
import lombok.RequiredArgsConstructor;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService
@RequiredArgsConstructor
public class OrderRpcServiceImpl implements OrderRpcService {

    private final OrderService orderService;

    @Override
    public Result cancelOrderByStock(String orderNo, Long userId) {
        return orderService.cancelOrderByStock(orderNo, userId);
    }

    @Override
    public Result getOrderByOrderNo(String orderNo) {
        return orderService.getOrderByOrderNoInternal(orderNo);
    }
}

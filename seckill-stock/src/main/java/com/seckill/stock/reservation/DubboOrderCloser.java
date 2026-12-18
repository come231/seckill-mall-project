package com.seckill.stock.reservation;

import com.seckill.rpc.api.order.OrderRpcService;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Component
public class DubboOrderCloser implements OrderCloser {

    @DubboReference
    private OrderRpcService orderRpcService;

    @Override
    public void closeForInsufficientStock(String orderNo, Long userId) {
        orderRpcService.cancelOrderByStock(orderNo, userId);
    }
}

package com.seckill.order.controller;

import com.seckill.common.core.Result;
import com.seckill.order.service.OrderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * 订单内部服务控制器
 * 供其他服务内部调用
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 订单内部服务控制器
 */
@RestController
@RequestMapping("/order/internal")
public class OrderInternalController {

    @Autowired
    private OrderService orderService;

    /**
     * description TODO: 库存不足时取消订单
     * 供库存服务调用
     *
     * @param orderNo
     *            订单号
     * @param userId
     *            用户ID
     * @return 取消结果
     */
    @PostMapping("/cancel-by-stock")
    public Result cancelOrderByStock(@RequestParam String orderNo, @RequestParam Long userId) {
        return orderService.cancelOrderByStock(orderNo, userId);
    }

    /**
     * description TODO: 根据订单号查询订单信息
     * 供库存服务消费半消息时解析
     *
     * @param orderNo
     *            订单号
     * @return 订单信息
     */
    @GetMapping("/by-order-no")
    public Result getOrderByOrderNo(@RequestParam String orderNo) {
        return orderService.getOrderByOrderNoInternal(orderNo);
    }
}

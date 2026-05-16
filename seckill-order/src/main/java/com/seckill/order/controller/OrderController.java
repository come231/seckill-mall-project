//package com.seckill.order.controller;
//
//import com.seckill.common.core.BaseEntity;
//import com.seckill.common.core.Result;
//import com.seckill.order.entity.Order;
//import com.seckill.order.service.OrderService;
//import com.seckill.order.vo.OrderVO;
//import org.springframework.web.bind.annotation.*;
//
//import javax.annotation.Resource;
//
//@RestController
//@RequestMapping("/order")
//public class OrderController {
//
//    @Resource
//    private OrderService orderService;
//
//    @GetMapping("/create")
//    public Result create(@RequestParam  Long userId,
//                         @RequestParam Long productId,
//                         @RequestParam Integer num) {
//
//        OrderVO orderVO =orderService.createOrder(userId, productId, num);
//
//        return Result.success(orderVO);
//    }
//
//    // 库存扣减成功 → 订单生效
//    @PostMapping("/confirm")
//    public Result confirm(@RequestParam Long orderId) {
//        Order order = orderService.getById(orderId);
//        if (order == null) {
//            return Result.error("订单不存在");
//        }
//        order.setStatus(0); // 待支付
//        orderService.updateById(order);
//        return Result.success(null);
//    }
//
//    // 库存不足 → 删除订单
//    @PostMapping("/delete")
//    public Result delete(@RequestParam Long orderId) {
//        orderService.removeById(orderId);
//        return Result.success("库存不足，订单创建失败");
//    }
//
//    //查询订单的处理状态
//    @GetMapping("/status")
//    public Result<Boolean> status(@RequestParam Long orderId) {
//        Order order = orderService.getById(orderId);
//        if (order.getStatus() == -1) {
//            return Result.error("订单未处理");
//        }
//        return Result.success(true);
//    }
//
//    //变更订单状态
//    @GetMapping("/change")
//    public Result<Boolean> change(@RequestParam Long orderId,
//                                  @RequestParam int status) {
//        Order order = orderService.getById(orderId);
//        if (order == null) {
//            return Result.error("订单不存在");
//        }
//        order.setStatus(status);//变更订单状态
//        orderService.updateById(order);
//        return Result.success(true);
//    }
//}

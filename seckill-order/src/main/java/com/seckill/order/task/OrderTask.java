//package com.seckill.order.task;
//
//import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
//import com.seckill.order.entity.Order;
//import com.seckill.order.feign.StockFeignClient;
//import com.seckill.order.mapper.OrderMapper;
//import lombok.extern.slf4j.Slf4j;
//import org.springframework.beans.factory.annotation.Autowired;
//import org.springframework.scheduling.annotation.Scheduled;
//import org.springframework.stereotype.Component;
//import org.springframework.transaction.annotation.Transactional;
//
//import java.time.LocalDateTime;
//import java.util.Date;
//import java.util.List;
//
///**
// * 自定义定时任务，实现订单状态定时处理
// */
//@Component
//@Slf4j
//public class OrderTask {
//    @Autowired
//    private OrderMapper orderMapper;
//
//
//    /**
//     * 处理支付超时订单
//     */
//    @Scheduled(cron = "0 * * * * ?")
//    @Transactional(rollbackFor = Exception.class)
//    public void processTimeoutOrder() {
//        log.info("处理支付超时订单：{}", new Date());
//
//        //超时30分钟，自动取消订单
//        LocalDateTime time = LocalDateTime.now().plusMinutes(-30);
//
//        //构建条件构造器
//        QueryWrapper<Order> orderQueryWrapper = new QueryWrapper<>();
//        orderQueryWrapper.eq("status",0)
//                .le("create_time",time);
//
//
//        List<Order> ordersList = orderMapper.selectList(orderQueryWrapper);
//
//        if (ordersList != null && !ordersList.isEmpty()) {
//            ordersList.forEach(order -> {
//                //设置订单状态为已取消
//                order.setStatus(2);
//                //设置订单更新时间
//                order.setUpdateTime(LocalDateTime.now());
//                orderMapper.updateById(order);
//                //更新库存
//                stockFeignClient.returnStock(order.getProductId(), order.getBuyNum());
//            });
//        }
//    }
//
//}

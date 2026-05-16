package com.seckill.order.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.seckill.order.entity.Order;
import com.seckill.order.entity.OrderItem;
import com.seckill.order.mapper.OrderItemMapper;
import com.seckill.order.service.OrderService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class OrderClearTask {

    @Resource
    private OrderService orderService;

    @Resource
    private OrderItemMapper orderItemMapper;

    /** 每小时执行一次 清理已取消订单 cron: 0 0 0/1 * * ? */
    @Scheduled(cron = "0 0 0/1 * * ?")
    public void clearCanceledOrder() {
        log.info("===== 开始执行【已取消订单】清理任务 =====");

        // 1. 计算时间：超过 1 天（24小时）前的订单
        LocalDateTime expireTime = LocalDateTime.now().minusDays(1);

        // 2. 查询条件：
        // 状态 = 已取消
        // 创建时间 < 一天前
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        wrapper
                        .eq(Order::getStatus, 2) // 2 = 已取消
                        .le(Order::getCreateTime, expireTime);

        List<Order> toRemove = orderService.list(wrapper);
        if (toRemove.isEmpty()) {
            log.info("===== 无需要清理的已取消订单 =====");
            return;
        }
        List<Long> ids = toRemove.stream().map(Order::getId).collect(Collectors.toList());
        orderItemMapper.delete(new LambdaQueryWrapper<OrderItem>().in(OrderItem::getOrderId, ids));
        boolean success = orderService.removeByIds(ids);

        log.info("===== 清理完成，删除订单数：{} =====", success ? ids.size() : 0);
    }
}

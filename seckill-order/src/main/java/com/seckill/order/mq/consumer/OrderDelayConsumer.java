package com.seckill.order.mq.consumer;

import com.alibaba.fastjson.JSON;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.common.core.Result;
import com.seckill.order.entity.Order;
import com.seckill.order.service.OrderService;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/** 订单延迟队列消费者 处理超时未支付订单自动取消 */
@Slf4j
@Component
@RocketMQMessageListener(topic = RocketMqConstant.ORDER_DELAY_TOPIC, consumerGroup = RocketMqConstant.ORDER_DELAY_CONSUMER_GROUP)
public class OrderDelayConsumer implements RocketMQListener<MessageExt> {

    @Resource
    private OrderService orderService;

    @Override
    public void onMessage(MessageExt message) {
        try {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            Map<String, Object> map = JSON.parseObject(json, Map.class);

            String orderNo = (String) map.get("orderNo");
            Long orderId = toLong(map.get("orderId"));
            Long userId = toLong(map.get("userId"));
            String action = (String) map.get("action");

            log.info(
                            "收到订单延迟消息: orderNo={}, orderId={}, userId={}, action={}",
                            orderNo,
                            orderId,
                            userId,
                            action);

            if ("timeout_cancel".equals(action)) {
                processTimeoutOrder(orderNo, orderId, userId);
            } else {
                log.warn("未知的延迟消息action: {}", action);
            }

        } catch (Exception e) {
            log.error("订单延迟消息处理失败", e);
            throw new RuntimeException("消费重试", e);
        }
    }

    /** 处理超时订单自动取消 */
    private void processTimeoutOrder(String orderNo, Long orderId, Long userId) {
        log.info("开始处理超时订单自动取消: orderNo={}, orderId={}", orderNo, orderId);

        Order order = null;
        if (orderId != null) {
            order = orderService.getById(orderId);
        }
        if (order == null && orderNo != null) {
            order = orderService.lambdaQuery().eq(Order::getOrderNo, orderNo).one();
        }

        if (order == null) {
            log.info("超时任务：订单不存在，跳过。orderNo={}", orderNo);
            return;
        }

        if (userId != null && !userId.equals(order.getUserId())) {
            log.warn("超时任务：userId不一致，orderNo={}, msgUserId={}, orderUserId={}",
                            orderNo, userId, order.getUserId());
            return;
        }

        if (order.getStatus() == null || order.getStatus() != 0) {
            log.info("超时任务：订单非待支付，无需取消。orderNo={}, status={}",
                            orderNo, order.getStatus());
            return;
        }

        // 使用系统自动取消方法（无需权限校验）
        Result cancelResult = orderService.autoCancelOrder(order.getId());
        if (cancelResult.getCode() == 200) {
            log.info("超时订单自动取消成功: orderNo={}", orderNo);
        } else {
            // 订单确实存在且仍待支付，却没取消成功（释放库存失败 / 库存侧订单锁被占用等）：
            // 必须抛出让 RocketMQ 重投，只打日志的话消息就算消费完了，订单永远待支付、Redis 预扣也永不回补
            log.error("超时订单自动取消失败，等待重投: orderNo={}, msg={}", orderNo, cancelResult.getMsg());
            throw new IllegalStateException("超时取消失败: " + cancelResult.getMsg());
        }
    }

    // 工具方法
    private Long toLong(Object o) {
        if (o == null)
            return null;
        return Long.valueOf(o.toString());
    }
}

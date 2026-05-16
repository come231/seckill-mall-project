package com.seckill.order.mq.consumer;

import com.alibaba.fastjson.JSON;
import com.seckill.common.constant.RedisConstant;
import com.seckill.common.dto.OrderCreateTxArg;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.order.service.OrderService;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 订单明细异步落库：与事务消息提交后发送的 order-item 消息配合，表并发能力。
 */
@Slf4j
@Component
@RocketMQMessageListener(
                topic = RocketMqConstant.ORDER_ITEM_TOPIC,
                consumerGroup = RocketMqConstant.ORDER_ITEM_CONSUMER_GROUP,
                maxReconsumeTimes = 3)
public class OrderItemInsertConsumer implements RocketMQListener<MessageExt> {

    @Resource
    private OrderService orderService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public void onMessage(MessageExt message) {
        try {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            Map<String, Object> map = JSON.parseObject(json, Map.class);
            Long orderId = toLong(map.get("orderId"));
            String argJson = map.get("argJson") == null ? null : map.get("argJson").toString();
            if (orderId == null || argJson == null) {
                log.warn("订单明细消息缺少 orderId 或 argJson");
                return;
            }
            OrderCreateTxArg arg = JSON.parseObject(argJson, OrderCreateTxArg.class);
            orderService.insertOrderItemsFromAsyncMessage(arg, orderId);
            String no = arg.getOrderNo();
            if (no != null) {
                stringRedisTemplate.delete(RedisConstant.ORDER_LINES_SNAPSHOT + no);
            }
            log.info("order_item 异步落库成功 orderId={} orderNo={}", orderId, no);
        } catch (Exception e) {
            log.error("订单明细消息消费失败，将重试", e);
            throw new RuntimeException("消费重试", e);
        }
    }

    private Long toLong(Object o) {
        if (o == null) {
            return null;
        }
        return Long.valueOf(o.toString());
    }
}

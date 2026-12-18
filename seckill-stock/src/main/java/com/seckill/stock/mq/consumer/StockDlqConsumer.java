package com.seckill.stock.mq.consumer;

import com.alibaba.fastjson.JSON;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.rpc.api.order.OrderRpcService;
import com.seckill.stock.reservation.StockReservation;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

/** 库存扣减 死信队列消费者 作用：处理多次重试失败的库存消息，保证数据最终一致 死信队列名称见 {@link RocketMqConstant#STOCK_DLQ_TOPIC} */
//主要用于处理购物车订单中的库存消费问题，如果订单中某个库存扣减失败，则将消息发送到死信队列，这里处理死信队列消息

@Slf4j
@Component
@RocketMQMessageListener(topic = RocketMqConstant.STOCK_DLQ_TOPIC, consumerGroup = RocketMqConstant.STOCK_DLQ_CONSUMER_GROUP)
public class StockDlqConsumer implements RocketMQListener<MessageExt> {

    @Resource
    private StockReservation stockReservation;

    @DubboReference
    private OrderRpcService orderRpcService;
    @Override
    public void onMessage(MessageExt message) {
        String orderNo = null;
        try {
            log.warn("收到库存死信消息 msgId={} 将执行兜底", message.getMsgId());

            // 1. 解析消息
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            Map<String, Object> map = JSON.parseObject(json, Map.class);
            orderNo = (String) map.get("orderNo");
            Long userId = toLong(map.get("userId"));
            Long productId = toLong(map.get("productId"));
            Integer num = toInt(map.get("num"));
            Object itemsObj = map.get("items");

            log.warn(
                            "死信订单解析 orderNo={} productId={} num={} userId={} batch={}",
                            orderNo,
                            productId,
                            num,
                            userId,
                            itemsObj != null);

            // ====================== 安全兜底策略 ======================
            // 1. 强制取消订单（防止订单待支付但库存异常）
            try {
                orderRpcService.cancelOrderByStock(orderNo, userId);
                log.warn("死信：已请求取消订单 orderNo={}", orderNo);
            } catch (Exception e) {
                log.error("死信：取消订单失败 orderNo={}", orderNo, e);
            }

            // 2. 释放库存：消息进死信说明 reserve 一直没成功，账本里没有"已扣减"标记，
            //    所以这里只会回补 Redis 预扣并打上"已释放"，迟到的 reserve 也会因此被跳过
            try {
                Map<Long, Integer> lines = new LinkedHashMap<>();
                if (itemsObj instanceof List && !((List<?>) itemsObj).isEmpty()) {
                    for (Object o : (List<?>) itemsObj) {
                        if (!(o instanceof Map)) {
                            continue;
                        }
                        Map<?, ?> m = (Map<?, ?>) o;
                        Long pid = toLong(m.get("productId"));
                        Integer n = toInt(m.get("num"));
                        if (pid != null && n != null && n > 0) {
                            lines.merge(pid, n, Integer::sum);
                        }
                    }
                } else if (productId != null && num != null && num > 0) {
                    lines.put(productId, num);
                }
                StockReservation.ReleaseOutcome outcome = stockReservation.release(orderNo, lines);
                log.warn("死信：库存已释放 orderNo={} outcome={} lines={}", orderNo, outcome, lines);
            } catch (Exception e) {
                log.error("死信：释放库存失败，需人工介入 orderNo={}", orderNo, e);
            }

            log.warn("死信消息处理结束 orderNo={}", orderNo);

        } catch (Exception e) {
            log.error("死信消息处理失败，需人工介入 orderNo={}", orderNo, e);
            // 死信里不要再抛异常，否则会无限循环
        }
    }

    private Long toLong(Object o) {
        if (o == null)
            return null;
        return Long.valueOf(o.toString());
    }

    private Integer toInt(Object o) {
        if (o == null)
            return null;
        return Integer.valueOf(o.toString());
    }
}

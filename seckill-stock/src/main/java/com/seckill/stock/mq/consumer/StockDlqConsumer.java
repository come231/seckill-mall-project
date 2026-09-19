package com.seckill.stock.mq.consumer;

import com.alibaba.fastjson.JSON;
import com.seckill.common.constant.RedisConstant;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.rpc.api.order.OrderRpcService;
import com.seckill.stock.service.StockService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

/** 库存扣减 死信队列消费者 作用：处理多次重试失败的库存消息，保证数据最终一致 死信队列名称见 {@link RocketMqConstant#STOCK_DLQ_TOPIC} */
//主要用于处理购物车订单中的库存消费问题，如果订单中某个库存扣减失败，则将消息发送到死信队列，这里处理死信队列消息

@Slf4j
@Component
@RocketMQMessageListener(topic = RocketMqConstant.STOCK_DLQ_TOPIC, consumerGroup = RocketMqConstant.STOCK_DLQ_CONSUMER_GROUP)
public class StockDlqConsumer implements RocketMQListener<MessageExt> {

    @Resource
    private StockService stockService;

    @DubboReference
    private OrderRpcService orderRpcService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;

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

            // 2. 强制归还 Redis 库存（保证 Redis 正确）
            try {
                if (itemsObj instanceof List && !((List<?>) itemsObj).isEmpty()) {
                    for (Object o : (List<?>) itemsObj) {
                        if (!(o instanceof Map)) {
                            continue;
                        }
                        Map<?, ?> m = (Map<?, ?>) o;
                        Long pid = toLong(m.get("productId"));
                        Integer n = toInt(m.get("num"));
                        if (pid != null && n != null && n > 0) {
                            stockService.returnStockToRedis(pid, n);
                            log.warn("死信：已归还 Redis 库存 productId={} num={} orderNo={}", pid, n, orderNo);
                        }
                    }
                    stringRedisTemplate.delete(RedisConstant.ORDER_STOCK_SYNC_PROCESSED + orderNo + ":batch");
                } else {
                    stockService.returnStockToRedis(productId, num);
                    log.warn("死信订单已归还 Redis 库存 productId={} orderNo={}", productId, orderNo);
                    stringRedisTemplate.delete(RedisConstant.ORDER_STOCK_SYNC_PROCESSED + orderNo);
                }
            } catch (Exception e) {
                log.error("死信：归还 Redis 库存失败 orderNo={}", orderNo, e);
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

package com.seckill.stock.mq.consumer;

import com.alibaba.fastjson.JSON;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.stock.buffer.ProductMessageHotKeyBuffer;
import com.seckill.stock.reservation.StockReservation;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 库存消费策略 B：<b>逐条消费 + ack</b>（{@code seckill.stock.consume-mode=ack}）。
 *
 * <p>扣减完成才返回，返回即 ack；抛异常则由 RocketMQ 按 {@code maxReconsumeTimes} 重投，
 * 重投耗尽进入 {@code %DLQ%stock-consumer-group}，由 {@link StockDlqConsumer} 兜底（关单 + 回补 Redis）。
 * 相比策略 A（{@link StockConsumer}）一致性更直接——没有「已 ack 但 DB 还没扣」的中间态，吞吐更低。
 *
 * <p>返回/抛异常的约定：
 * <ul>
 * <li>{@code DONE} / {@code ALREADY_DONE}：正常返回（ack）；</li>
 * <li>{@code INSUFFICIENT}：{@link StockReservation} 已关单并回补，这是业务终态，正常返回（不重试）；</li>
 * <li>DB / Redis / Dubbo 异常：原样抛出，触发重投；</li>
 * <li>消息本身非法（缺字段 / 数字非法）：重投不会变好，记录错误后 ack 丢弃。</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "seckill.stock", name = "consume-mode", havingValue = "ack")
@RocketMQMessageListener(
        topic = RocketMqConstant.STOCK_DEDUCT_TOPIC,
        consumerGroup = RocketMqConstant.STOCK_CONSUMER_GROUP,
        maxReconsumeTimes = 5)
public class StockAckConsumer implements RocketMQListener<MessageExt> {

    @Resource
    private StockReservation stockReservation;
    @Resource
    private ProductMessageHotKeyBuffer hotKeyBuffer;

    @Override
    public void onMessage(MessageExt message) {
        Map<String, Object> map = parse(message);
        if (map == null) {
            return;
        }
        if ("CART_LINE".equals(map.get("bizType")) || "CART_BATCH".equals(map.get("bizType"))) {
            log.warn("购物车库存消息误入秒杀 Topic，已忽略 orderNo={}", map.get("orderNo"));
            return;
        }
        hotKeyBuffer.recordMessage(map.get("productId"));

        StockReservation.SingleOrder line = StockReservation.SingleOrder.fromMessage(map);
        if (line == null) {
            log.error("库存消息字段缺失或非法，丢弃 msgId={} body={}", message.getMsgId(), map);
            return;
        }
        StockReservation.Outcome outcome = stockReservation.reserve(line.orderNo, line.userId,
            java.util.Collections.singletonList(new StockReservation.Item(line.productId, line.num)));
        if (outcome != StockReservation.Outcome.DONE) {
            log.warn("订单库存扣减结果 orderNo={} outcome={}", line.orderNo, outcome);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(MessageExt message) {
        try {
            return JSON.parseObject(new String(message.getBody(), StandardCharsets.UTF_8), Map.class);
        } catch (Exception e) {
            log.error("库存消息体不是合法 JSON，丢弃 msgId={}", message.getMsgId(), e);
            return null;
        }
    }

}

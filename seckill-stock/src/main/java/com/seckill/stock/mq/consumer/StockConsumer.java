package com.seckill.stock.mq.consumer;

import com.alibaba.fastjson.JSON;
import com.seckill.common.constant.RedisConstant;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.common.util.RedisUtil;
import com.seckill.common.util.RedissonUtil;
import com.seckill.stock.buffer.ProductMessageHotKeyBuffer;
import com.seckill.stock.reservation.StockReservation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.autoconfigure.RocketMQProperties;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * 库存消费策略 A：<b>批量聚合 + 定时消费</b>（{@code seckill.stock.consume-mode=batch}，默认）。
 *
 * <p>MQ 监听器只把消息搬进 Redis 队列并立即 ack；后台单线程每隔
 * {@code seckill.stock.batch.interval-ms} 取一批，按商品聚合成一条 UPDATE。吞吐高，
 * 代价是「MQ 已 ack 而 DB 还没扣」——靠 Redis 队列 + {@link StockReservation} 的幂等标记兜底：
 * 一批只有处理完才会从队列移除，失败则留在队列里下一轮重试。
 *
 * <p>与 {@link StockAckConsumer}（策略 B，逐条消费 + ack）同 topic / 同 group，互斥加载。
 */
@Slf4j
@Component("StockConsumer")
@ConditionalOnProperty(prefix = "seckill.stock", name = "consume-mode", havingValue = "batch", matchIfMissing = true)
public class StockConsumer implements SmartLifecycle {

    @Resource
    private StockReservation stockReservation;
    @Resource
    private RocketMQTemplate rocketMQTemplate;
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private RedissonUtil redissonUtil;
    @Resource
    private RocketMQProperties rocketMQProperties;

    /**
     * 商品消息热点缓冲器。纯观测用途：只统计消息量、识别热点商品，不参与扣减决策。
     */
    @Resource
    private ProductMessageHotKeyBuffer hotKeyBuffer;

    /** 单批最多处理的消息数 */
    @Value("${seckill.stock.batch.size:1024}")
    private int batchSize = 1024;

    /** 定时聚合间隔（毫秒） */
    @Value("${seckill.stock.batch.interval-ms:50}")
    private long flushIntervalMs = 50;

    private volatile boolean running = false;
    private DefaultMQPushConsumer consumer;

    /** 后台守护线程：定时把 Redis 队列里攒的消息批量处理。 */
    private final ScheduledExecutorService flushExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "stock-batch-flush");
        t.setDaemon(true);
        return t;
    });

    @Override
    public void start() {
        if (running) {
            throw new IllegalStateException("Consumer is already running");
        }
        try {
            initConsumer();
            running = true;
            log.info("StockConsumer(batch) started.");
        } catch (Exception e) {
            log.error("Failed to start StockConsumer", e);
            throw new RuntimeException("Failed to start consumer", e);
        }
    }

    @Override
    public void stop() {
        if (running) {
            if (consumer != null) {
                consumer.shutdown();
                log.info("消费者已关闭，不再接收新消息");
            }
            flushExecutor.shutdown();
            try {
                if (!flushExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                    flushExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                flushExecutor.shutdownNow();
            }

            // 把队列里剩余的消息处理完
            if (redisUtil.getListSize(RedisConstant.STOCK_QUEUE) > 0) {
                log.info("应用关闭，消费剩余 {} 条消息", redisUtil.getListSize(RedisConstant.STOCK_QUEUE));
                flushBuffer();
            }
            running = false;
            log.info("StockConsumer stopped.");
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void initConsumer() throws Exception {
        consumer = new DefaultMQPushConsumer(RocketMqConstant.STOCK_CONSUMER_GROUP);
        consumer.setNamesrvAddr(rocketMQProperties.getNameServer());
        consumer.setPullBatchSize(100);
        consumer.setConsumeMessageBatchMaxSize(1024);
        // 线程少一点，让消息在本地队列里先堆起来再批量消费
        consumer.setConsumeThreadMax(4);
        consumer.setConsumeThreadMin(4);
        consumer.setPullInterval(1);
        consumer.setPullThresholdForQueue(1024);
        consumer.subscribe(RocketMqConstant.STOCK_DEDUCT_TOPIC, "*");

        // 监听器只负责入队，入队成功即 ack
        consumer.setMessageListener((MessageListenerConcurrently) (msgs, context) -> {
            for (MessageExt msg : msgs) {
                enqueue(new String(msg.getBody()));
            }
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });
        consumer.start();

        flushExecutor.scheduleWithFixedDelay(this::flushBuffer, flushIntervalMs, flushIntervalMs,
            TimeUnit.MILLISECONDS);
        log.info("StockConsumer initialized with batch aggregation. interval={}ms, batchSize={}",
            flushIntervalMs, batchSize);
    }

    /** 把一条 MQ 消息体转成队列元素入队；购物车消息误入时忽略。 */
    void enqueue(String body) {
        Map<String, Object> msgMap = JSON.parseObject(body, Map.class);
        if ("CART_LINE".equals(msgMap.get("bizType")) || "CART_BATCH".equals(msgMap.get("bizType"))) {
            log.warn("购物车库存消息误入秒杀 Topic，已忽略 orderNo={}", msgMap.get("orderNo"));
            return;
        }
        // 传原始值：解析失败时观测层自己吞掉，不在监听器里抛异常
        hotKeyBuffer.recordMessage(msgMap.get("productId"));
        Map<String, Object> map = new HashMap<>();
        map.put("productId", msgMap.get("productId"));
        map.put("num", msgMap.get("num"));
        map.put("orderNo", msgMap.get("orderNo"));
        map.put("userId", msgMap.get("userId"));
        redisUtil.leftPush(RedisConstant.STOCK_QUEUE, map);
    }

    /** 定时任务入口：取队列里最老的一批处理。 */
    void flushBuffer() {
        boolean locked = false;
        try {
            locked = redissonUtil.tryLock(RedisConstant.LOCK_STOCK_BATCH_QUEUE, 0, TimeUnit.SECONDS);
            if (!locked) {
                return;
            }
            if (redisUtil.getListSize(RedisConstant.STOCK_QUEUE) == 0) {
                return;
            }
            // leftPush 入队 → 列表头是最新、尾是最老；取尾部 batchSize 条
            List<Object> all = redisUtil.getList(RedisConstant.STOCK_QUEUE);
            if (all == null || all.isEmpty()) {
                return;
            }
            List<Object> batch = all.subList(Math.max(0, all.size() - batchSize), all.size());
            log.info("定时聚合消费，本次处理 {} 条消息", batch.size());
            processBatch(batch);
        } catch (Exception e) {
            // 没有弹出队列，下一轮会重试；幂等标记保证已处理的订单不会被重复扣
            log.error("定时批量处理消息失败，保留在队列等待重试", e);
        } finally {
            if (locked) {
                try {
                    redissonUtil.unlock(RedisConstant.LOCK_STOCK_BATCH_QUEUE);
                } catch (Exception e) {
                    // 解锁异常不能抛出，否则 ScheduledExecutorService 会停止后续定时执行
                    log.error("释放库存批队列锁失败", e);
                }
            }
        }
    }

    /**
     * 处理一批消息，成功后从队列尾部弹出同样数量的元素。
     *
     * <p>先处理、后弹出：处理中抛异常则一条都不弹，整批留待下一轮。字段缺失/无法解析的消息
     * 无救（重试也不会变好），转发 DLQ 后算作已处理。
     *
     * @param msgs 队列尾部的一批（顺序与 Redis 列表一致，最老的在末尾）
     * @return 从队列弹出的条数
     */
    int processBatch(List<Object> msgs) {
        List<StockReservation.SingleOrder> lines = new ArrayList<>();
        List<Map<String, Object>> invalid = new ArrayList<>();
        for (Object msg : msgs) {
            @SuppressWarnings("unchecked")
            Map<String, Object> msgMap = (Map<String, Object>) msg;
            StockReservation.SingleOrder line = StockReservation.SingleOrder.fromMessage(msgMap);
            if (line == null) {
                invalid.add(msgMap);
            } else {
                lines.add(line);
            }
        }
        Map<String, StockReservation.Outcome> outcomes = stockReservation.reserveBatch(lines);
        outcomes.forEach((orderNo, outcome) -> {
            if (outcome != StockReservation.Outcome.DONE) {
                log.warn("订单库存扣减结果 orderNo={} outcome={}", orderNo, outcome);
            }
        });
        // 扣减成功后才转发 DLQ：批处理抛异常重试时不会重复投递
        for (Map<String, Object> msgMap : invalid) {
            log.warn("消息字段缺失或非法，转 DLQ: {}", msgMap);
            sendToDlqAsync(msgMap);
        }
        for (int i = 0; i < msgs.size(); i++) {
            redisUtil.rightPop(RedisConstant.STOCK_QUEUE);
        }
        return msgs.size();
    }

    /** 使用 RocketMQTemplate 异步发送到 DLQ 主题，不阻塞消费线程。 */
    private void sendToDlqAsync(Map<String, Object> msgMap) {
        try {
            String destination = RocketMqConstant.STOCK_DLQ_TOPIC + ":*";
            rocketMQTemplate.asyncSend(destination, msgMap, new SendCallback() {
                @Override
                public void onSuccess(SendResult sendResult) {
                    log.info("异步发送DLQ消息成功, orderNo={}, msgId={}", msgMap.get("orderNo"), sendResult.getMsgId());
                }

                @Override
                public void onException(Throwable e) {
                    // 投递 DLQ 失败，消息丢失，需人工兜底
                    log.error("异步发送DLQ消息失败！orderNo={}, msg={}", msgMap.get("orderNo"), msgMap, e);
                }
            });
        } catch (Exception e) {
            log.error("构建DLQ消息异常, msg={}", msgMap, e);
        }
    }
}

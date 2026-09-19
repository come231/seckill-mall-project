package com.seckill.stock.mq.consumer;

import com.alibaba.fastjson.JSON;
import com.seckill.common.constant.RedisConstant;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.common.exception.ServiceException;
import com.seckill.common.util.RedisUtil;
import com.seckill.common.util.RedissonUtil;
import com.seckill.stock.buffer.ProductMessageHotKeyBuffer;
import com.seckill.stock.mapper.StockMapper;
import com.seckill.stock.service.StockService;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.autoconfigure.RocketMQProperties;
import org.apache.rocketmq.spring.core.RocketMQTemplate;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;

import static com.seckill.common.constant.RocketMqConstant.STOCK_DLQ_TOPIC;

/**
 * @author 杨
 * @version 1.0
 * @date 2026/4/21 20:06
 * @description TODO: 处理库存扣减业务
 */

@Slf4j
@Component("StockConsumer")
public class StockConsumer implements SmartLifecycle {

    @Resource
    private StockService stockService;
    @Resource
    private StockMapper stockMapper;
    @Autowired
    private RedissonUtil redissonUtil;

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Resource
    private RedisUtil redisUtil;

    @Resource
    private RocketMQProperties rocketMQProperties;

    /**
     * 商品消息热点缓冲器。纯观测用途：只统计消息量、识别热点商品。
     * 不参与扣减决策，也不改变下面监听器「入队 → 每 50ms 聚合落库」的既有流程。
     */
    @Resource
    private ProductMessageHotKeyBuffer hotKeyBuffer;

    // 运行状态
    private volatile boolean running = false;
    // RocketMq消息队列
    private DefaultMQPushConsumer consumer;

    // ==============================
    // Redis消息队列 + 定时聚合
    // ==============================
    //开一个后台守护线程，每隔 50ms 跑一次 flushBuffer ()，把 Redis 里攒的消息批量处理。
    private final ScheduledExecutorService flushExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "stock-batch-flush");
        t.setDaemon(true);//主线程关闭，它自动关闭
//        不会阻止服务关闭
//        后台默默聚合，不影响主线
        return t;
    });

    // 批量配置
    private static final int BATCH_SIZE = 1024;           // 最大批量大小
    private static final long FLUSH_INTERVAL_MS = 50;    // 定时触发间隔50ms


    @Override
    public void start() {
        if (running) {
            throw new IllegalStateException("Consumer is already running");
        }
        try {
            initConsumer();
            running = true;
            log.info("StockConsumer started successfully.");
        } catch (Exception e) {
            log.error("Failed to start StockConsumer", e);
            throw new RuntimeException("Failed to start consumer", e);
        }
    }

    @Override
    public void stop() {
        if (running) {
            //先关闭消费者
            if (consumer != null) {
                consumer.shutdown();
                log.info("消费者已关闭，不再接收新消息");
            }
            // 先停止定时任务
            flushExecutor.shutdown();
            try {
                // 等待最后一次任务完成
                if (!flushExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                    flushExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                flushExecutor.shutdownNow();
            }

            // 消费完队列中剩余的消息
            if (!redisUtil.getList(RedisConstant.STOCK_QUEUE).isEmpty()) {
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
        String topic = RocketMqConstant.STOCK_DEDUCT_TOPIC;
        String consumerGroup = RocketMqConstant.STOCK_CONSUMER_GROUP;
        String nameServer = rocketMQProperties.getNameServer();

        // 创建消费者
        consumer = new DefaultMQPushConsumer(consumerGroup);
        consumer.setNamesrvAddr(nameServer);

        // ==============================
        // 【关键】批量消费配置
        // ==============================

        // 每次从Broker拉取的最大消息数（官方限制默认32,可以修改配置）
        consumer.setPullBatchSize(100);


        // 每次消费的最大消息数
        consumer.setConsumeMessageBatchMaxSize(1024);

        // 【关键】减少消费线程，让消息在本地队列堆积后再批量消费
        // 线程数越少，消费能力越弱，ProcessQueue越容易堆积满100条
        consumer.setConsumeThreadMax(4);  // 4个线程
        consumer.setConsumeThreadMin(4);

        // 拉取间隔保持1ms，从本地队列拉取消息消费
        consumer.setPullInterval(1);

        // 设置本地队列缓存大小（默认1000），填满后暂停拉取，等待消费
        consumer.setPullThresholdForQueue(1024);

        // 订阅主题
        consumer.subscribe(topic, "*");

        // 注册消息监听器 - 消息存入Redis
        consumer.setMessageListener((MessageListenerConcurrently) (msgs, context) -> {
            // 消息存入Redis（非阻塞，队列满时直接消费）
            for (MessageExt msg : msgs) {
                String body = new String(msg.getBody());
                Map<String, Object> msgMap = JSON.parseObject(body, Map.class);
                if ("CART_LINE".equals(msgMap.get("bizType")) || "CART_BATCH".equals(msgMap.get("bizType"))) {
                    log.warn("购物车库存消息误入秒杀 Topic，已忽略 orderNo={}", msgMap.get("orderNo"));
                    continue;
                }
                // 热点观测：productId 此刻刚解析出来，记一笔。
                // 传原始值而不是 toLong(...) 的结果：解析失败时观测层自己吞掉，
                // 绝不在这里抛异常，免得把「脏字段」的失败点提前到监听器里（那会改变重投行为）。
                hotKeyBuffer.recordMessage(msgMap.get("productId"));
                Map<String, Object> map=new HashMap<>();
                map.put("productId", msgMap.get("productId"));
                map.put("num", msgMap.get("num"));
                map.put("orderNo", msgMap.get("orderNo"));
                // 将消息存入Redis
                redisUtil.leftPush(RedisConstant.STOCK_QUEUE, map);
            }
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });

        consumer.start();

        // 启动定时聚合任务：每50ms批量消费
        flushExecutor.scheduleWithFixedDelay(
            this::flushBuffer,
            FLUSH_INTERVAL_MS,
            FLUSH_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        );

        log.info("StockConsumer initialized with batch aggregation. interval={}ms, batchSize={}",
            FLUSH_INTERVAL_MS, BATCH_SIZE);
    }

    /**
     * 【核心】定时批量处理本地队列中的消息
     * 每50ms触发一次，将积累的消息批量消费
     */
    private void flushBuffer() {
        try {
            int bufferSize = redisUtil.getListSize(RedisConstant.STOCK_QUEUE);
            if (bufferSize == 0) {
                return;
            }
            List<Object> batch = redisUtil.getList(RedisConstant.STOCK_QUEUE);
            if (!batch.isEmpty()) {
                log.info("定时聚合消费，本次处理 {} 条消息",
                    batch.size());
                processBatch(batch);
            }
        } catch (Exception e) {
            log.error("定时批量处理消息失败", e);
        }
    }

    /**
     * 批量处理消息（核心业务逻辑）
     */
    private void processBatch(List<Object> msgs) {
        Map<Long, Integer> productStockMap = new HashMap<>();
        MessageExt msgExt=null;
        for (Object msg : msgs) {
            Map<String, Object> msgMap=new HashMap<>();
            try {
                msgMap = (Map<String, Object>) msg;
                String orderNo = (String) msgMap.get("orderNo");
                Long productId = toLong(msgMap.get("productId"));
                Integer count = toInt(msgMap.get("num"));

                if (orderNo == null || productId == null || count == null) {
                    log.warn("消息字段缺失，跳过: {}", msgMap);
                    //发送消息到死信队列
                    sendToDlqAsync(msgMap);
                    //加入死信队列
                    redisUtil.leftPush(RedisConstant.DELAY_QUEUE, msg);
                    //删除队列元素
                    redisUtil.rightPop(RedisConstant.STOCK_QUEUE);
                    continue;
                }
                //合并同商品库存
                productStockMap.merge(productId, count, Integer::sum);
                // 删除元素
                redisUtil.rightPop(RedisConstant.STOCK_QUEUE);
            } catch (Exception e) {
                log.error("解析消息失败: {}",msgMap);
                redisUtil.leftPush(RedisConstant.DELAY_QUEUE, msg);
            }
        }
        // 批量扣减库存
        for (Map.Entry<Long, Integer> entry : productStockMap.entrySet()) {
            try {
                int rows = stockMapper.deductStockAtom(entry.getKey(), entry.getValue());
                if (rows <= 0) {
                    log.error("库存不足，扣减失败，productId={}", entry.getKey());
                    // 标记失败，需要补偿处理
                } else {
                    log.debug("批量扣减库存成功，productId={}, num={}", entry.getKey(), entry.getValue());
                }
            } catch (Exception e) {
                log.error("扣减库存异常，productId={}", entry.getKey(), e);
            }
        }
    }

    /**
     * 发送订单创建成功通知
     */
    private void sendOrderSuccessNotice(String orderNo, Long orderId, Long userId, Long productId, Integer num) {
        try {
            Map<String, Object> noticeMap = new HashMap<>();
            noticeMap.put("orderNo", orderNo);
            noticeMap.put("orderId", orderId);
            noticeMap.put("userId", userId);
            noticeMap.put("productId", productId);
            noticeMap.put("num", num);
            noticeMap.put("type", "order_created");
            noticeMap.put("title", "订单创建成功");
            noticeMap.put("content", String.format("您的订单 %s 已创建成功，等待支付。", orderNo));
            noticeMap.put("timestamp", System.currentTimeMillis());

            rocketMQTemplate.convertAndSend(RocketMqConstant.ORDER_SUCCESS_TOPIC, noticeMap);
            log.info("订单创建成功通知已发送，orderNo: {}", orderNo);
        } catch (Exception e) {
            log.error("发送订单创建成功通知失败", e);
        }
    }
    /**
     * 使用 RocketMQTemplate 异步发送消息到RocketDLQ主题，不阻塞主线程
     */
    private void sendToDlqAsync(Map<String, Object> msgMap) {
        try {
            // destination格式: topic:tag
            String destination = RocketMqConstant.STOCK_DLQ_TOPIC + ":*";
            // 直接传对象，template自动序列化（你也可以手动JSON字符串）
            rocketMQTemplate.asyncSend(destination, msgMap, new SendCallback() {
                @Override
                public void onSuccess(SendResult sendResult) {
                    log.info("【RocketMQTemplate】异步发送DLQ消息成功, orderNo={}, msgId={}",
                        msgMap.get("orderNo"), sendResult.getMsgId());
                }

                @Override
                public void onException(Throwable e) {
                    log.error("【RocketMQTemplate】异步发送DLQ消息失败！orderNo={}, msg={}", msgMap.get("orderNo"), msgMap, e);
                    // 告警：投递DLQ失败，消息丢失，人工兜底
                }
            });
        } catch (Exception e) {
            log.error("构建DLQ消息异常, msg={}", msgMap, e);
        }
    }
    private Long toLong(Object o) {
        if (o == null) {
            return null;
        }
        return Long.valueOf(o.toString());
    }

    private Integer toInt(Object o) {
        if (o == null) {
            return null;
        }
        return Integer.valueOf(o.toString());
    }

}

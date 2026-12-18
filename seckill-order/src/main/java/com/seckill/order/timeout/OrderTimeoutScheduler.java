package com.seckill.order.timeout;

import com.seckill.common.constant.RocketMqConstant;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

/**
 * 订单超时取消的发送端：订单落库后发一条延时消息，到期由 {@code OrderDelayConsumer} 检查订单是否
 * 仍待支付并调用 autoCancelOrder。
 *
 * <p>单商品秒杀订单与购物车订单共用，保证两条下单路径的超时规则一致。
 * 发送失败只记日志、不影响下单（订单已经落库，最坏情况是这一单不会自动超时）。
 *
 * <p><b>超时时间用配置 {@code seckill.order.timeout-minutes}（默认 30）</b>，但只能取 RocketMQ 延时等级
 * 对应的几档（见 {@link #delayLevelFor}），非法值在启动时直接失败。为什么不按秒发送：
 * {@code syncSendDelayTimeSeconds} 依赖 5.x Broker 的定时轮，而 docker 编排里是 4.9.4，
 * 4.x Broker 会忽略该属性、消息立刻投递，订单刚创建就会被"超时取消"。延时等级在 4.x / 5.x 都支持。
 */
@Slf4j
@Component
public class OrderTimeoutScheduler {

    /** 默认超时（分钟） */
    public static final int DEFAULT_TIMEOUT_MINUTES = 30;

    private static final long SEND_TIMEOUT_MS = 3000L;

    /** 分钟 → RocketMQ 默认延时等级（messageDelayLevel = 1s 5s 10s 30s 1m 2m 3m 4m 5m 6m 7m 8m 9m 10m 20m 30m 1h 2h）。 */
    private static final Map<Integer, Integer> LEVEL_BY_MINUTES = new HashMap<>();

    static {
        for (int m = 1; m <= 10; m++) {
            LEVEL_BY_MINUTES.put(m, m + 4); // 1m=5 ... 10m=14
        }
        LEVEL_BY_MINUTES.put(20, 15);
        LEVEL_BY_MINUTES.put(30, 16);
        LEVEL_BY_MINUTES.put(60, 17);
        LEVEL_BY_MINUTES.put(120, 18);
    }

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Value("${seckill.order.timeout-minutes:" + DEFAULT_TIMEOUT_MINUTES + "}")
    private int timeoutMinutes = DEFAULT_TIMEOUT_MINUTES;

    /** 启动时校验配置，写错了立刻失败，而不是等到下单时才发现超时不生效。 */
    @PostConstruct
    void validate() {
        log.info("订单超时取消：{} 分钟（延时等级 {}）", timeoutMinutes, delayLevelFor(timeoutMinutes));
    }

    public void schedule(String orderNo, Long orderId, Long userId) {
        try {
            Map<String, Object> delayMsg = new HashMap<>();
            delayMsg.put("orderNo", orderNo);
            delayMsg.put("orderId", orderId);
            delayMsg.put("userId", userId);
            delayMsg.put("action", "timeout_cancel");
            rocketMQTemplate.syncSend(RocketMqConstant.ORDER_DELAY_TOPIC,
                MessageBuilder.withPayload(delayMsg).build(), SEND_TIMEOUT_MS, delayLevelFor(timeoutMinutes));
            log.info("订单延迟取消消息已发送，orderNo={}，{}分钟后自动取消", orderNo, timeoutMinutes);
        } catch (Exception e) {
            log.error("发送订单延迟取消消息失败，orderNo={}", orderNo, e);
        }
    }

    /**
     * 把超时分钟数换成 RocketMQ 延时等级。
     *
     * @throws IllegalArgumentException 不是支持的取值（1~10、20、30、60、120 分钟）
     */
    static int delayLevelFor(int minutes) {
        Integer level = LEVEL_BY_MINUTES.get(minutes);
        if (level == null) {
            throw new IllegalArgumentException("seckill.order.timeout-minutes=" + minutes
                + " 不受支持，RocketMQ 延时等级只有：1~10、20、30、60、120 分钟");
        }
        return level;
    }
}

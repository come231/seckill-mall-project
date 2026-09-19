package com.seckill.order.listener;

import com.alibaba.fastjson.JSON;
import com.seckill.common.constant.RedisConstant;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.common.dto.OrderCreateTxArg;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.util.RedisUtil;
import com.seckill.order.entity.Order;
import com.seckill.order.service.OrderService;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.annotation.Resource;

import com.seckill.rpc.api.stock.StockRpcService;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.config.annotation.DubboReference;
import org.apache.rocketmq.spring.annotation.RocketMQTransactionListener;
import org.apache.rocketmq.spring.core.RocketMQLocalTransactionListener;
import org.apache.rocketmq.spring.core.RocketMQLocalTransactionState;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

/** RocketMQ 半消息事务：本地事务成功则提交消息到库存服务；失败则回滚半消息并归还 Redis 预扣。 */
@Slf4j
@Component
@RocketMQTransactionListener
public class OrderTransactionListener implements RocketMQLocalTransactionListener {

    @Resource
    private OrderService orderService;

    @DubboReference
    private StockRpcService stockRpcService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    /**
     * 订单超时时间（分钟）
     */
    private static final int ORDER_TIMEOUT_MINUTES = 30;
    @Autowired
    private RedisUtil redisUtil;

    @Override
    public RocketMQLocalTransactionState executeLocalTransaction(Message message, Object arg) {
        if (!(arg instanceof OrderCreateTxArg)) {
            log.error("事务参数类型错误: {}", arg);
            return RocketMQLocalTransactionState.ROLLBACK;
        }
        OrderCreateTxArg tx = (OrderCreateTxArg) arg;
        String orderNo = tx.getOrderNo();
        String prepareKey = RedisConstant.ORDER_TX_PREFIX + orderNo;
        try {
            ProductDTO product = tx.getProduct();
            Long productId =tx.getProductId();
            Integer num = tx.getNum();
            Long userId = tx.getUserId();

            BigDecimal listPrice = product.getPrice();
            BigDecimal seckillSnap = product.getSeckillPrice() != null ? product.getSeckillPrice() : BigDecimal.ZERO;
            BigDecimal payUnit = product.getSeckillPrice() != null ? product.getSeckillPrice() : listPrice;
            BigDecimal lineTotal = payUnit.multiply(new BigDecimal(num));
            Order order = new Order();
            order.setOrderNo(orderNo);
            order.setUserId(userId);
            order.setTotalAmount(lineTotal);
            order.setStatus(0);
            //true订单创建成功！
            boolean flag=orderService.save(order);
            log.info("订单主表写入成功，orderNo={}", orderNo);
            if (!flag) {
                //归还单个商品的Redis库存
                Map<Long,Integer> products=new HashMap<>();
                products.put(productId,num);
                stockRpcService.returnRedisStock(products);
                throw new IllegalStateException("订单主表未写入 orderNo=" + orderNo);
            }
            String snapKey = RedisConstant.ORDER_LINES_SNAPSHOT + orderNo;
            stringRedisTemplate
                .opsForValue()
                .set(snapKey, JSON.toJSONString(tx), RedisConstant.ORDER_LINES_SNAPSHOT_TTL_DAYS,
                    TimeUnit.DAYS);
            Map<String, Object> itemMsg = new HashMap<>();
            itemMsg.put("orderId", order.getId());
            itemMsg.put("orderNo", orderNo);
            itemMsg.put("argJson", JSON.toJSONString(tx));
            try {
                log.info("订单明细 MQ 发送成功，orderNo={}", orderNo);
                rocketMQTemplate.syncSend(RocketMqConstant.ORDER_ITEM_TOPIC, MessageBuilder.withPayload(itemMsg).build());
            } catch (Exception e) {
                log.error("订单明细 MQ 发送失败，改同步落库 orderNo={}", orderNo, e);
                orderService.insertOrderItemsFromAsyncMessage(tx, order.getId());
                stringRedisTemplate.delete(snapKey);
            }

//             发送延迟消息，30分钟后自动取消订单
            sendDelayCancelMessage(tx);
//             发送订单成功通知
            sendOrderSuccessNotice(orderNo, order.getId(),userId,productId, num);
            log.info("订单 MQ 发送成功，orderNo={}", orderNo);
            return RocketMQLocalTransactionState.COMMIT;
        } catch (Exception e) {
            log.error("订单本地事务失败 orderNo={}", orderNo, e);
            stringRedisTemplate.delete(prepareKey);
            try {
                orderService.returnRedisStockForTx(tx);
            } catch (Exception ex) {
                log.error("归还 Redis 预扣失败 orderNo={}", orderNo, ex);
            }
            return RocketMQLocalTransactionState.ROLLBACK;
        }
    }

    @Override
    public RocketMQLocalTransactionState checkLocalTransaction(Message message) {
        String orderNo = extractOrderNo(message);
        if (orderNo == null) {
            return RocketMQLocalTransactionState.ROLLBACK;
        }
        if (orderService.existsByOrderNo(orderNo)) {
            return RocketMQLocalTransactionState.COMMIT;
        }
        String prepareKey = RedisConstant.ORDER_TX_PREFIX + orderNo;
        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(prepareKey))) {
            return RocketMQLocalTransactionState.UNKNOWN;
        }
        return RocketMQLocalTransactionState.ROLLBACK;
    }

    /**
     * 发送延迟取消订单消息
     * 30分钟后自动取消未支付订单
     */
    private void sendDelayCancelMessage(OrderCreateTxArg tx) {
        try {
            // 查询订单获取 orderId
            Order order = orderService.lambdaQuery()
                .eq(Order::getOrderNo, tx.getOrderNo())
                .one();

            if (order == null) {
                log.error("发送延迟消息失败：订单不存在，orderNo={}", tx.getOrderNo());
                return;
            }

            // 组装延迟取消消息
            Map<String, Object> delayMsg = new HashMap<>();
            delayMsg.put("orderNo", tx.getOrderNo());
            delayMsg.put("orderId", order.getId());
            delayMsg.put("userId", tx.getUserId());
            delayMsg.put("action", "timeout_cancel");

            // 发送延迟消息（30分钟）
            // RocketMQ 延迟级别：1s 5s 10s 30s 1m 2m 3m 4m 5m 6m 7m 8m 9m 10m 20m 30m 1h 2h
            // level=16 对应 30分钟
            Message<Map<String, Object>> message = MessageBuilder.withPayload(delayMsg)
                .build();

            rocketMQTemplate.syncSendDelayTimeSeconds(
                RocketMqConstant.ORDER_DELAY_TOPIC,
                message,
                ORDER_TIMEOUT_MINUTES * 60); // 30分钟

            log.info("订单延迟取消消息已发送，orderNo={}，{}分钟后自动取消",
                tx.getOrderNo(), ORDER_TIMEOUT_MINUTES);
        } catch (Exception e) {
            log.error("发送订单延迟取消消息失败，orderNo={}", tx.getOrderNo(), e);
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

    @SuppressWarnings("unchecked")
    private String extractOrderNo(Message message) {
        try {
            Object payload = message.getPayload();
            if (payload instanceof OrderCreateTxArg) {
                return ((OrderCreateTxArg) payload).getOrderNo();
            }
            if (payload instanceof Map) {
                Object o = ((Map<String, Object>) payload).get("orderNo");
                return o != null ? o.toString() : null;
            }
        } catch (Exception e) {
            log.warn("解析事务消息 orderNo 失败", e);
        }
        return null;
    }
}

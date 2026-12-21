package com.seckill.order.listener;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.seckill.common.constant.RedisConstant;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.common.dto.OrderCreateTxArg;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.util.RedisUtil;
import com.seckill.order.entity.Order;
import com.seckill.order.service.OrderService;
import com.seckill.order.timeout.OrderTimeoutScheduler;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
    private OrderTimeoutScheduler orderTimeoutScheduler;

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Autowired
    private RedisUtil redisUtil;

    private TransactionTemplate transactionTemplate;

    @Autowired
    public void setPlatformTransactionManager(PlatformTransactionManager transactionManager) {
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public RocketMQLocalTransactionState executeLocalTransaction(Message message, Object arg) {
        if (!(arg instanceof OrderCreateTxArg)) {
            log.error("事务参数类型错误: {}", arg);
            return RocketMQLocalTransactionState.ROLLBACK;
        }
        OrderCreateTxArg tx = (OrderCreateTxArg) arg;
        String orderNo = tx.getOrderNo();
        String snapKey = RedisConstant.ORDER_LINES_SNAPSHOT + orderNo;
        try {
            Order savedOrder = executeInDbTransaction(() -> {
                ProductDTO product = tx.getProduct();
                Integer num = tx.getNum();
                Long userId = tx.getUserId();

                BigDecimal listPrice = product.getPrice();
                BigDecimal payUnit = product.getSeckillPrice() != null ? product.getSeckillPrice() : listPrice;
                BigDecimal lineTotal = payUnit.multiply(new BigDecimal(num));
                Order order = new Order();
                order.setOrderNo(orderNo);
                order.setUserId(userId);
                order.setTotalAmount(lineTotal);
                order.setStatus(0);
                boolean flag = orderService.save(order);
                if (!flag) {
                    // 归还由下面 catch 统一做一次，这里不能再还，否则同一数量被归还两次
                    throw new IllegalStateException("订单主表未写入 orderNo=" + orderNo);
                }
                log.info("订单主表写入成功，orderNo={}", orderNo);

                stringRedisTemplate
                    .opsForValue()
                    .set(snapKey, JSON.toJSONString(tx), RedisConstant.ORDER_LINES_SNAPSHOT_TTL_DAYS,
                        TimeUnit.DAYS);

                Map<String, Object> itemMsg = new HashMap<>();
                itemMsg.put("orderId", order.getId());
                itemMsg.put("orderNo", orderNo);
                itemMsg.put("argJson", JSON.toJSONString(tx));
                try {
                    rocketMQTemplate.syncSend(RocketMqConstant.ORDER_ITEM_TOPIC,
                        MessageBuilder.withPayload(itemMsg).build());
                    log.info("秒杀订单明细 MQ 已发送 orderNo={}", orderNo);
                } catch (Exception e) {
                    log.error("秒杀订单明细 MQ 失败，改同步落库 orderNo={}", orderNo, e);
                    orderService.insertOrderItemsFromAsyncMessage(tx, order.getId());
                    stringRedisTemplate.delete(snapKey);
                }
                return order;
            });

            // 数据库事务已提交：再发延时取消消息（发送失败只记日志，不影响下单）
            orderTimeoutScheduler.schedule(orderNo, savedOrder.getId(), tx.getUserId());
            return RocketMQLocalTransactionState.COMMIT;
        } catch (Exception e) {
            log.error("订单本地事务失败，已回滚数据库事务 orderNo={}", orderNo, e);
            try {
                stringRedisTemplate.delete(snapKey);
            } catch (Exception ex) {
                log.warn("清理失败订单快照异常 orderNo={}", orderNo, ex);
            }
            try {
                orderService.returnRedisStockForTx(tx);
            } catch (Exception ex) {
                log.error("归还 Redis 预扣失败 orderNo={}", orderNo, ex);
            }
            return RocketMQLocalTransactionState.ROLLBACK;
        }
    }

    private <T> T executeInDbTransaction(java.util.function.Supplier<T> action) {
        if (transactionTemplate == null) {
            return action.get();
        }
        return transactionTemplate.execute(status -> {
            try {
                return action.get();
            } catch (RuntimeException ex) {
                status.setRollbackOnly();
                throw ex;
            }
        });
    }

    @Override
    public RocketMQLocalTransactionState checkLocalTransaction(Message message) {
        String orderNo = extractOrderNo(message);
        if (orderNo == null) {
            log.warn("事务回查未能解析出 orderNo，返回 ROLLBACK");
            return RocketMQLocalTransactionState.ROLLBACK;
        }
        if (orderService.existsByOrderNo(orderNo)) {
            return RocketMQLocalTransactionState.COMMIT;
        }
        return RocketMQLocalTransactionState.ROLLBACK;
    }

    @SuppressWarnings("unchecked")
    private String extractOrderNo(Message message) {
        if (message == null) {
            return null;
        }
        try {
            Object payload = message.getPayload();
            if (payload instanceof byte[]) {
                String json = new String((byte[]) payload, StandardCharsets.UTF_8);
                String orderNo = parseOrderNoFromJson(json);
                if (orderNo != null) {
                    return orderNo;
                }
            } else if (payload instanceof String) {
                String orderNo = parseOrderNoFromJson((String) payload);
                if (orderNo != null) {
                    return orderNo;
                }
            } else if (payload instanceof OrderCreateTxArg) {
                String orderNo = ((OrderCreateTxArg) payload).getOrderNo();
                if (orderNo != null && !orderNo.isEmpty()) {
                    return orderNo;
                }
            } else if (payload instanceof Map) {
                Object o = ((Map<String, Object>) payload).get("orderNo");
                if (o != null && !o.toString().isEmpty()) {
                    return o.toString();
                }
            }
        } catch (Exception e) {
            log.warn("解析事务消息 payload 中的 orderNo 失败", e);
        }
        // 兜底：从消息头提取 orderNo
        try {
            if (message.getHeaders() != null) {
                Object headerVal = message.getHeaders().get("orderNo");
                if (headerVal != null && !headerVal.toString().isEmpty()) {
                    return headerVal.toString();
                }
            }
        } catch (Exception e) {
            log.warn("解析事务消息 header 中的 orderNo 失败", e);
        }
        return null;
    }

    private String parseOrderNoFromJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        JSONObject obj = JSON.parseObject(json);
        if (obj == null) {
            return null;
        }
        String orderNo = obj.getString("orderNo");
        return (orderNo != null && !orderNo.isEmpty()) ? orderNo : null;
    }
}

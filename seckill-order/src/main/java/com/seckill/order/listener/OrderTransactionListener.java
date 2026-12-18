package com.seckill.order.listener;

import com.alibaba.fastjson.JSON;
import com.seckill.common.constant.RedisConstant;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.common.dto.OrderCreateTxArg;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.util.RedisUtil;
import com.seckill.order.entity.Order;
import com.seckill.order.service.OrderService;
import com.seckill.order.timeout.OrderTimeoutScheduler;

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
    private OrderTimeoutScheduler orderTimeoutScheduler;

    @Resource
    private RocketMQTemplate rocketMQTemplate;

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
        try {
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
            //true订单创建成功！
            boolean flag=orderService.save(order);
            log.info("订单主表写入成功，orderNo={}", orderNo);
            if (!flag) {
                // 归还由下面 catch 统一做一次，这里不能再还，否则同一数量被归还两次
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
                rocketMQTemplate.syncSend(RocketMqConstant.ORDER_ITEM_TOPIC,
                    MessageBuilder.withPayload(itemMsg).build());
                log.info("秒杀订单明细 MQ 已发送 orderNo={}", orderNo);
            } catch (Exception e) {
                log.error("秒杀订单明细 MQ 失败，改同步落库 orderNo={}", orderNo, e);
                orderService.insertOrderItemsFromAsyncMessage(tx, order.getId());
                stringRedisTemplate.delete(snapKey);
            }
            // 发送延时消息，30 分钟后若仍未支付则自动取消（发送失败只记日志，不影响下单）
            orderTimeoutScheduler.schedule(orderNo, order.getId(), userId);
            return RocketMQLocalTransactionState.COMMIT;
        } catch (Exception e) {
            log.error("订单本地事务失败 orderNo={}", orderNo, e);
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
        return RocketMQLocalTransactionState.ROLLBACK;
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

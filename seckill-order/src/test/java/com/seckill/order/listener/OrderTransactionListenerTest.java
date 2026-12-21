package com.seckill.order.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seckill.common.dto.OrderCreateTxArg;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.constant.RedisConstant;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.order.entity.Order;
import com.seckill.order.service.OrderService;
import com.seckill.rpc.api.stock.StockRpcService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import org.apache.rocketmq.spring.core.RocketMQLocalTransactionState;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** 下单本地事务：成功 COMMIT；任何失败 ROLLBACK 且<b>只归还一次</b> Redis 预扣。 */
@ExtendWith(MockitoExtension.class)
class OrderTransactionListenerTest {

    @Mock
    private OrderService orderService;
    @Mock
    private StockRpcService stockRpcService;
    @Mock
    private StringRedisTemplate stringRedisTemplate;
    @Mock
    private com.seckill.order.timeout.OrderTimeoutScheduler orderTimeoutScheduler;
    @Mock
    private RocketMQTemplate rocketMQTemplate;
    @Mock
    private PlatformTransactionManager transactionManager;
    @InjectMocks
    private OrderTransactionListener listener;

    private TransactionStatus txStatus;

    @BeforeEach
    void setUpTxManager() {
        txStatus = new SimpleTransactionStatus();
        lenient().when(transactionManager.getTransaction(any())).thenReturn(txStatus);
        listener.setPlatformTransactionManager(transactionManager);
    }

    private static OrderCreateTxArg tx() {
        ProductDTO p = new ProductDTO();
        p.setPrice(new BigDecimal("10.00"));
        p.setSeckillPrice(new BigDecimal("6.00"));
        return OrderCreateTxArg.single("NO1", 7L, 1L, 2, p);
    }

    private static Message<?> msgOf(String orderNo) {
        return MessageBuilder.withPayload(Collections.singletonMap("orderNo", orderNo)).build();
    }

    @Test
    @SuppressWarnings("unchecked")
    void successCommitsAndPricesWithSeckillPrice() {
        ValueOperations<String, String> ops = org.mockito.Mockito.mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(ops);
        when(orderService.save(any(Order.class))).thenReturn(true);

        RocketMQLocalTransactionState state = listener.executeLocalTransaction(msgOf("NO1"), tx());

        assertEquals(RocketMQLocalTransactionState.COMMIT, state);
        org.mockito.ArgumentCaptor<Order> saved = org.mockito.ArgumentCaptor.forClass(Order.class);
        verify(orderService).save(saved.capture());
        assertEquals(0, new BigDecimal("12.00").compareTo(saved.getValue().getTotalAmount()));
        assertEquals(0, saved.getValue().getStatus());
        verify(orderService, never()).returnRedisStockForTx(any());
    }

    @Test
    void saveReturningFalseRollsBackAndReturnsRedisStockExactlyOnce() {
        when(orderService.save(any(Order.class))).thenReturn(false);
        OrderCreateTxArg tx = tx();

        assertEquals(RocketMQLocalTransactionState.ROLLBACK, listener.executeLocalTransaction(msgOf("NO1"), tx));

        verify(orderService, times(1)).returnRedisStockForTx(tx);
        // 监听器自己不能再直接还一次（以前这里会和 catch 里的归还叠成两次）
        verifyNoInteractions(stockRpcService);
    }

    @Test
    void saveThrowingRollsBackAndReturnsRedisStockExactlyOnce() {
        when(orderService.save(any(Order.class))).thenThrow(new IllegalStateException("db down"));
        OrderCreateTxArg tx = tx();

        assertEquals(RocketMQLocalTransactionState.ROLLBACK, listener.executeLocalTransaction(msgOf("NO1"), tx));

        verify(orderService, times(1)).returnRedisStockForTx(tx);
        verifyNoInteractions(stockRpcService);
    }

    @Test
    void wrongArgTypeRollsBackWithoutTouchingStock() {
        assertEquals(RocketMQLocalTransactionState.ROLLBACK, listener.executeLocalTransaction(msgOf("NO1"), "oops"));

        verifyNoInteractions(orderService, stockRpcService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void successSchedulesTimeoutCancelWithSavedOrderId() {
        ValueOperations<String, String> ops = org.mockito.Mockito.mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(ops);
        when(orderService.save(any(Order.class))).thenAnswer(inv -> {
            ((Order) inv.getArgument(0)).setId(42L);
            return true;
        });

        listener.executeLocalTransaction(msgOf("NO1"), tx());

        verify(orderTimeoutScheduler).schedule("NO1", 42L, 7L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void successPublishesOrderItemMessage() {
        ValueOperations<String, String> ops = org.mockito.Mockito.mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(ops);
        when(orderService.save(any(Order.class))).thenAnswer(inv -> {
            ((Order) inv.getArgument(0)).setId(42L);
            return true;
        });

        listener.executeLocalTransaction(msgOf("NO1"), tx());

        verify(rocketMQTemplate).syncSend(eq(RocketMqConstant.ORDER_ITEM_TOPIC), any(Message.class));
        verify(orderService, never()).insertOrderItemsFromAsyncMessage(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void orderItemMqFailureFallsBackToSynchronousInsert() {
        ValueOperations<String, String> ops = org.mockito.Mockito.mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(ops);
        when(orderService.save(any(Order.class))).thenAnswer(inv -> {
            ((Order) inv.getArgument(0)).setId(42L);
            return true;
        });
        doThrow(new IllegalStateException("broker down")).when(rocketMQTemplate)
            .syncSend(eq(RocketMqConstant.ORDER_ITEM_TOPIC), any(Message.class));
        OrderCreateTxArg tx = tx();

        assertEquals(RocketMQLocalTransactionState.COMMIT,
            listener.executeLocalTransaction(msgOf("NO1"), tx));

        verify(orderService).insertOrderItemsFromAsyncMessage(tx, 42L);
        verify(stringRedisTemplate).delete(RedisConstant.ORDER_LINES_SNAPSHOT + "NO1");
    }

    @Test
    void failedLocalTransactionSchedulesNoTimeout() {
        when(orderService.save(any(Order.class))).thenReturn(false);

        listener.executeLocalTransaction(msgOf("NO1"), tx());

        verifyNoInteractions(orderTimeoutScheduler);
    }

    @Test
    void checkCommitsIffOrderRowExists() {
        when(orderService.existsByOrderNo("NO1")).thenReturn(true);
        when(orderService.existsByOrderNo("NO2")).thenReturn(false);

        assertEquals(RocketMQLocalTransactionState.COMMIT, listener.checkLocalTransaction(msgOf("NO1")));
        assertEquals(RocketMQLocalTransactionState.ROLLBACK, listener.checkLocalTransaction(msgOf("NO2")));
    }

    @Test
    void checkCommitsWhenPayloadIsRocketMqJsonBytes() {
        when(orderService.existsByOrderNo("ORD_BYTES_1")).thenReturn(true);
        when(orderService.existsByOrderNo("ORD_BYTES_2")).thenReturn(false);

        byte[] okBytes = "{\"orderNo\":\"ORD_BYTES_1\",\"productId\":1,\"num\":2}".getBytes(StandardCharsets.UTF_8);
        byte[] missBytes = "{\"orderNo\":\"ORD_BYTES_2\",\"productId\":1,\"num\":2}".getBytes(StandardCharsets.UTF_8);

        assertEquals(RocketMQLocalTransactionState.COMMIT,
            listener.checkLocalTransaction(MessageBuilder.withPayload(okBytes).build()));
        assertEquals(RocketMQLocalTransactionState.ROLLBACK,
            listener.checkLocalTransaction(MessageBuilder.withPayload(missBytes).build()));
    }

    @Test
    void checkReadsOrderNoFromHeaderWhenPayloadUnparseable() {
        when(orderService.existsByOrderNo("ORD_HDR_1")).thenReturn(true);

        Message<byte[]> msg = MessageBuilder
            .withPayload("not-json".getBytes(StandardCharsets.UTF_8))
            .setHeader("orderNo", "ORD_HDR_1")
            .build();

        assertEquals(RocketMQLocalTransactionState.COMMIT, listener.checkLocalTransaction(msg));
    }

    @Test
    void checkReturnsRollbackOnMalformedBytesWithoutHeader() {
        Message<byte[]> msg = MessageBuilder
            .withPayload("{bad-json".getBytes(StandardCharsets.UTF_8))
            .build();

        assertEquals(RocketMQLocalTransactionState.ROLLBACK, listener.checkLocalTransaction(msg));
        verifyNoInteractions(orderService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void failureAfterOrderSaveRollsBackDbTransactionAndReturnsRedisStockOnce() {
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(ops);
        when(orderService.save(any(Order.class))).thenAnswer(inv -> {
            ((Order) inv.getArgument(0)).setId(99L);
            return true;
        });
        doThrow(new IllegalStateException("redis down")).when(ops).set(any(), any(), any(Long.class), any());
        OrderCreateTxArg tx = tx();

        assertEquals(RocketMQLocalTransactionState.ROLLBACK, listener.executeLocalTransaction(msgOf("NO1"), tx));

        // 核心验收：save(order) 之后发生异常，数据库事务必须回滚（绝不残留幽灵订单）
        verify(transactionManager, times(1)).rollback(txStatus);
        verify(transactionManager, never()).commit(any());
        verify(orderService, times(1)).returnRedisStockForTx(tx);
        verifyNoInteractions(orderTimeoutScheduler);
    }
}

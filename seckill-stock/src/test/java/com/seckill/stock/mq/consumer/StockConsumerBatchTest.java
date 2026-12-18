package com.seckill.stock.mq.consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seckill.common.constant.RedisConstant;
import com.seckill.common.util.RedisUtil;
import com.seckill.common.util.RedissonUtil;
import com.seckill.stock.buffer.ProductMessageHotKeyBuffer;
import com.seckill.stock.reservation.StockReservation;
import com.seckill.stock.reservation.StockReservation.Outcome;
import com.seckill.stock.reservation.StockReservation.SingleOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

/** 策略 A（批量聚合 + 定时消费）：队列的弹出时机、无效消息转 DLQ、批大小。 */
@ExtendWith(MockitoExtension.class)
class StockConsumerBatchTest {

    @Mock
    private StockReservation stockReservation;
    @Mock
    private RedisUtil redisUtil;
    @Mock
    private RocketMQTemplate rocketMQTemplate;
    @Mock
    private ProductMessageHotKeyBuffer hotKeyBuffer;
    @Mock
    private RedissonUtil redissonUtil;
    @InjectMocks
    private StockConsumer consumer;

    private static Map<String, Object> msg(String orderNo, Object productId, Object num) {
        Map<String, Object> m = new HashMap<>();
        m.put("orderNo", orderNo);
        m.put("productId", productId);
        m.put("num", num);
        m.put("userId", 7);
        return m;
    }

    @Test
    void validBatchGoesToDeductorThenPopsExactlyThatManyFromQueue() {
        List<Object> batch = Arrays.asList(msg("B", 1, 3), msg("A", 1, 2));
        Map<String, Outcome> outcomes = new LinkedHashMap<>();
        outcomes.put("B", Outcome.DONE);
        outcomes.put("A", Outcome.DONE);
        when(stockReservation.reserveBatch(any())).thenReturn(outcomes);

        int popped = consumer.processBatch(batch);

        assertEquals(2, popped);
        ArgumentCaptor<List<SingleOrder>> lines = ArgumentCaptor.forClass(List.class);
        verify(stockReservation).reserveBatch(lines.capture());
        assertEquals(2, lines.getValue().size());
        assertEquals("B", lines.getValue().get(0).orderNo);
        assertEquals(7L, lines.getValue().get(0).userId);
        verify(redisUtil, times(2)).rightPop(RedisConstant.STOCK_QUEUE);
    }

    @Test
    void deductorFailureLeavesWholeBatchInQueueAndSendsNothingToDlq() {
        when(stockReservation.reserveBatch(any())).thenThrow(new IllegalStateException("db down"));
        List<Object> batch = Arrays.asList(msg("B", 1, 3), msg("BAD", null, 1));

        assertThrows(IllegalStateException.class, () -> consumer.processBatch(batch));

        verify(redisUtil, never()).rightPop(anyString());
        verify(rocketMQTemplate, never()).asyncSend(anyString(), any(Object.class), any(SendCallback.class));
    }

    @Test
    void invalidMessageGoesToDlqAndIsStillPopped() {
        List<Object> batch = Arrays.asList(msg("OK", 1, 1), msg("BAD", "not-a-number", 1));

        int popped = consumer.processBatch(batch);

        assertEquals(2, popped);
        ArgumentCaptor<List<SingleOrder>> lines = ArgumentCaptor.forClass(List.class);
        verify(stockReservation).reserveBatch(lines.capture());
        assertEquals(1, lines.getValue().size());
        verify(rocketMQTemplate).asyncSend(eq("%DLQ%stock-consumer-group:*"), any(Object.class),
            any(SendCallback.class));
        verify(redisUtil, times(2)).rightPop(RedisConstant.STOCK_QUEUE);
    }

    @Test
    void flushTakesOnlyTheOldestBatchSizeMessagesFromTheTail() {
        ReflectionTestUtils.setField(consumer, "batchSize", 2);
        when(redissonUtil.tryLock(anyString(), eq(0L), eq(java.util.concurrent.TimeUnit.SECONDS))).thenReturn(true);
        // leftPush 入队：头部最新，尾部最老
        List<Object> all = new ArrayList<>(Arrays.asList(
            msg("NEW", 1, 1), msg("MID", 1, 1), msg("OLD2", 1, 1), msg("OLD1", 1, 1)));
        when(redisUtil.getListSize(RedisConstant.STOCK_QUEUE)).thenReturn(4);
        when(redisUtil.getList(RedisConstant.STOCK_QUEUE)).thenReturn(all);

        consumer.flushBuffer();

        ArgumentCaptor<List<SingleOrder>> lines = ArgumentCaptor.forClass(List.class);
        verify(stockReservation).reserveBatch(lines.capture());
        assertEquals(Arrays.asList("OLD2", "OLD1"),
            Arrays.asList(lines.getValue().get(0).orderNo, lines.getValue().get(1).orderNo));
        verify(redisUtil, times(2)).rightPop(RedisConstant.STOCK_QUEUE);
    }

    @Test
    void flushSwallowsFailureSoSchedulerKeepsRunning() {
        when(redissonUtil.tryLock(anyString(), eq(0L), eq(java.util.concurrent.TimeUnit.SECONDS))).thenReturn(true);
        when(redisUtil.getListSize(RedisConstant.STOCK_QUEUE)).thenReturn(1);
        when(redisUtil.getList(RedisConstant.STOCK_QUEUE)).thenReturn(new ArrayList<Object>(Arrays.asList(msg("A", 1, 1))));
        when(stockReservation.reserveBatch(any())).thenThrow(new IllegalStateException("db down"));

        consumer.flushBuffer();

        verify(redisUtil, never()).rightPop(anyString());
    }

    @Test
    void flushDoesNothingWhenAnotherInstanceOwnsQueueLock() {
        when(redissonUtil.tryLock(anyString(), eq(0L), eq(java.util.concurrent.TimeUnit.SECONDS))).thenReturn(false);

        consumer.flushBuffer();

        verify(redisUtil, never()).getListSize(anyString());
        verify(redisUtil, never()).rightPop(anyString());
    }

    @Test
    void lockFailureIsSwallowedSoSchedulerCanRunAgain() {
        when(redissonUtil.tryLock(anyString(), eq(0L), eq(java.util.concurrent.TimeUnit.SECONDS)))
            .thenThrow(new IllegalStateException("redis down"));

        assertDoesNotThrow(() -> consumer.flushBuffer());

        verify(redisUtil, never()).getListSize(anyString());
    }

    @Test
    void enqueueCarriesUserIdAndIgnoresCartMessages() {
        consumer.enqueue("{\"orderNo\":\"A\",\"userId\":7,\"productId\":1,\"num\":2,\"action\":\"sync_stock\"}");
        consumer.enqueue("{\"orderNo\":\"C\",\"bizType\":\"CART_BATCH\"}");

        ArgumentCaptor<Object> pushed = ArgumentCaptor.forClass(Object.class);
        verify(redisUtil, times(1)).leftPush(eq(RedisConstant.STOCK_QUEUE), pushed.capture());
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) pushed.getValue();
        assertEquals("A", m.get("orderNo"));
        assertEquals(7, m.get("userId"));
        verify(hotKeyBuffer, times(1)).recordMessage((Object) 1);
    }
}

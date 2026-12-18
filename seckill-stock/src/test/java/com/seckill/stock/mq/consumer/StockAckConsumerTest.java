package com.seckill.stock.mq.consumer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seckill.stock.buffer.ProductMessageHotKeyBuffer;
import com.seckill.stock.reservation.StockReservation;
import com.seckill.stock.reservation.StockReservation.Item;
import com.seckill.stock.reservation.StockReservation.Outcome;
import java.nio.charset.StandardCharsets;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.AnnotatedBeanDefinitionReader;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.boot.test.util.TestPropertyValues;

/** 策略 B（逐条消费 + ack）：返回 = ack，抛异常 = 交给 RocketMQ 重投；以及两种策略的互斥装配。 */
@ExtendWith(MockitoExtension.class)
class StockAckConsumerTest {

    @Mock
    private StockReservation stockReservation;
    @Mock
    private ProductMessageHotKeyBuffer hotKeyBuffer;
    @InjectMocks
    private StockAckConsumer consumer;

    private static MessageExt message(String json) {
        MessageExt m = new MessageExt();
        m.setBody(json.getBytes(StandardCharsets.UTF_8));
        return m;
    }

    private static final String VALID = "{\"orderNo\":\"A\",\"userId\":7,\"productId\":1,\"num\":2}";

    @Test
    void doneAndAlreadyDoneBothAck() {
        when(stockReservation.reserve(any(), any(), any())).thenReturn(Outcome.DONE, Outcome.ALREADY_DONE);

        assertDoesNotThrow(() -> consumer.onMessage(message(VALID)));
        assertDoesNotThrow(() -> consumer.onMessage(message(VALID)));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.List<Item>> items = ArgumentCaptor.forClass(java.util.List.class);
        verify(stockReservation, org.mockito.Mockito.times(2)).reserve(org.mockito.ArgumentMatchers.eq("A"),
            org.mockito.ArgumentMatchers.eq(7L), items.capture());
        assertEquals(1L, items.getValue().get(0).productId);
        assertEquals(2, items.getValue().get(0).num);
    }

    @Test
    void orderLockBusyPropagatesSoBrokerRedelivers() {
        when(stockReservation.reserve(any(), any(), any()))
            .thenThrow(new StockReservation.LockBusyException("A"));

        assertThrows(StockReservation.LockBusyException.class, () -> consumer.onMessage(message(VALID)));
    }

    @Test
    void insufficientStockIsBusinessTerminalStateSoItAcksInsteadOfRetrying() {
        when(stockReservation.reserve(any(), any(), any())).thenReturn(Outcome.INSUFFICIENT);

        assertDoesNotThrow(() -> consumer.onMessage(message(VALID)));
    }

    @Test
    void infrastructureFailurePropagatesSoBrokerRedelivers() {
        when(stockReservation.reserve(any(), any(), any())).thenThrow(new IllegalStateException("db down"));

        assertThrows(IllegalStateException.class, () -> consumer.onMessage(message(VALID)));
    }

    @Test
    void illegalMessagesAreDroppedWithoutRetryOrDeduct() {
        assertDoesNotThrow(() -> consumer.onMessage(message("not json")));
        assertDoesNotThrow(() -> consumer.onMessage(message("{\"orderNo\":\"A\"}")));
        assertDoesNotThrow(() -> consumer.onMessage(message("{\"orderNo\":\"A\",\"productId\":1,\"num\":-1}")));

        verifyNoInteractions(stockReservation);
    }

    @Test
    void cartMessagesAreIgnored() {
        consumer.onMessage(message("{\"orderNo\":\"C\",\"bizType\":\"CART_BATCH\"}"));

        verify(stockReservation, never()).reserve(any(), any(), any());
    }

    // ---- 互斥装配：不 refresh 上下文（StockConsumer 是 SmartLifecycle，refresh 会去连 RocketMQ） ----

    private static boolean[] registered(String mode) {
        GenericApplicationContext ctx = new GenericApplicationContext();
        if (mode != null) {
            TestPropertyValues.of("seckill.stock.consume-mode=" + mode).applyTo(ctx);
        }
        new AnnotatedBeanDefinitionReader(ctx).register(StockConsumer.class, StockAckConsumer.class);
        return new boolean[] {ctx.containsBeanDefinition("StockConsumer"),
            ctx.containsBeanDefinition("stockAckConsumer")};
    }

    @Test
    void batchModeLoadsOnlyTheBatchConsumer() {
        boolean[] r = registered("batch");
        assertTrue(r[0]);
        assertFalse(r[1]);
    }

    @Test
    void ackModeLoadsOnlyTheAckConsumer() {
        boolean[] r = registered("ack");
        assertFalse(r[0]);
        assertTrue(r[1]);
    }

    @Test
    void unsetModeKeepsLegacyBatchBehaviour() {
        boolean[] r = registered(null);
        assertTrue(r[0]);
        assertFalse(r[1]);
    }
}

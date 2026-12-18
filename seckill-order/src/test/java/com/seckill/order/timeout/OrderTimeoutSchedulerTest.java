package com.seckill.order.timeout;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import java.util.Map;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;

@ExtendWith(MockitoExtension.class)
class OrderTimeoutSchedulerTest {

    @Mock
    private RocketMQTemplate rocketMQTemplate;
    @InjectMocks
    private OrderTimeoutScheduler scheduler;

    @Test
    @SuppressWarnings("unchecked")
    void sendsDefaultThirtyMinuteDelayLevelCarryingOrderIdentity() {
        scheduler.schedule("NO1", 42L, 7L);

        ArgumentCaptor<Message<?>> sent = ArgumentCaptor.forClass(Message.class);
        verify(rocketMQTemplate).syncSend(eq("order-delay-topic"), sent.capture(), anyLong(), eq(16));
        Map<String, Object> body = (Map<String, Object>) sent.getValue().getPayload();
        assertEquals("NO1", body.get("orderNo"));
        assertEquals(42L, body.get("orderId"));
        assertEquals(7L, body.get("userId"));
        assertEquals("timeout_cancel", body.get("action"));
    }

    @Test
    void sendFailureIsSwallowedSoPlacingTheOrderIsNotAffected() {
        doThrow(new IllegalStateException("broker down")).when(rocketMQTemplate)
            .syncSend(any(String.class), any(Message.class), anyLong(), anyInt());

        assertDoesNotThrow(() -> scheduler.schedule("NO1", 42L, 7L));
    }

    @Test
    void configuredMinutesMapToTheMatchingDelayLevel() {
        org.springframework.test.util.ReflectionTestUtils.setField(scheduler, "timeoutMinutes", 10);

        scheduler.schedule("NO1", 42L, 7L);

        verify(rocketMQTemplate).syncSend(eq("order-delay-topic"), any(Message.class), anyLong(), eq(14));
    }

    @Test
    void levelTableMatchesRocketMqDefaultDelayLevels() {
        // messageDelayLevel = 1s 5s 10s 30s 1m 2m 3m 4m 5m 6m 7m 8m 9m 10m 20m 30m 1h 2h
        assertEquals(5, OrderTimeoutScheduler.delayLevelFor(1));
        assertEquals(14, OrderTimeoutScheduler.delayLevelFor(10));
        assertEquals(15, OrderTimeoutScheduler.delayLevelFor(20));
        assertEquals(16, OrderTimeoutScheduler.delayLevelFor(30));
        assertEquals(17, OrderTimeoutScheduler.delayLevelFor(60));
        assertEquals(18, OrderTimeoutScheduler.delayLevelFor(120));
    }

    @Test
    void unsupportedMinutesFailFastAtStartup() {
        org.springframework.test.util.ReflectionTestUtils.setField(scheduler, "timeoutMinutes", 45);

        assertThrows(IllegalArgumentException.class, () -> scheduler.validate());
        assertThrows(IllegalArgumentException.class, () -> OrderTimeoutScheduler.delayLevelFor(0));
    }
}

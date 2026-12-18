package com.seckill.order.mq.consumer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seckill.common.core.Result;
import com.seckill.order.entity.Order;
import com.seckill.order.service.OrderService;
import java.nio.charset.StandardCharsets;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 超时取消：取消失败必须抛出让 MQ 重投；订单已不是待支付 / 不存在则正常结束。 */
@ExtendWith(MockitoExtension.class)
class OrderDelayConsumerTest {

    @Mock
    private OrderService orderService;
    @InjectMocks
    private OrderDelayConsumer consumer;

    private Order order;

    @BeforeEach
    void setUp() {
        order = new Order();
        order.setId(1L);
        order.setOrderNo("NO1");
        order.setUserId(7L);
        order.setStatus(0);
    }

    private static MessageExt msg() {
        MessageExt m = new MessageExt();
        m.setBody("{\"orderNo\":\"NO1\",\"orderId\":1,\"userId\":7,\"action\":\"timeout_cancel\"}"
            .getBytes(StandardCharsets.UTF_8));
        return m;
    }

    @Test
    void cancelsPendingOrder() {
        when(orderService.getById(1L)).thenReturn(order);
        when(orderService.autoCancelOrder(1L)).thenReturn(Result.success("ok"));

        assertDoesNotThrow(() -> consumer.onMessage(msg()));

        verify(orderService).autoCancelOrder(1L);
    }

    @Test
    void cancelFailureThrowsSoBrokerRedelivers() {
        when(orderService.getById(1L)).thenReturn(order);
        when(orderService.autoCancelOrder(1L)).thenReturn(Result.error("订单自动取消失败"));

        assertThrows(RuntimeException.class, () -> consumer.onMessage(msg()));
    }

    @Test
    void alreadyPaidOrderIsLeftAlone() {
        order.setStatus(1);
        when(orderService.getById(1L)).thenReturn(order);

        assertDoesNotThrow(() -> consumer.onMessage(msg()));

        verify(orderService, never()).autoCancelOrder(1L);
    }
}

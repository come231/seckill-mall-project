package com.seckill.order.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seckill.common.core.Result;
import com.seckill.common.exception.ServiceException;
import com.seckill.order.entity.Order;
import com.seckill.order.entity.OrderItem;
import com.seckill.order.mapper.OrderItemMapper;
import com.seckill.order.service.impl.OrderServiceImpl;
import com.seckill.rpc.api.stock.StockRpcService;
import java.util.Collections;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/** 取消订单：先向库存服务 release、确认成功之后才把订单置为已取消；release 失败则取消失败、状态不变。 */
@ExtendWith(MockitoExtension.class)
class CancelOrderReleasesStockFirstTest {

    @Mock
    private StockRpcService stockRpcService;
    @Mock
    private OrderItemMapper orderItemMapper;
    @Mock
    private StringRedisTemplate stringRedisTemplate;
    @InjectMocks
    private OrderServiceImpl service;

    private OrderServiceImpl spied;
    private Order order;

    @BeforeEach
    void setUp() {
        order = new Order();
        order.setId(1L);
        order.setOrderNo("NO1");
        order.setUserId(7L);
        order.setStatus(0);
        spied = spy(service);
        doReturn(order).when(spied).getById(1L);
        org.mockito.Mockito.lenient().doReturn(true).when(spied).updateById(any(Order.class));
    }

    private void orderHasItem(long productId, int num) {
        OrderItem item = new OrderItem();
        item.setProductId(productId);
        item.setBuyNum(num);
        when(orderItemMapper.selectList(any())).thenReturn(Collections.singletonList(item));
    }

    @Test
    void releasesStockBeforeMarkingCancelled() {
        orderHasItem(5L, 2);
        when(stockRpcService.releaseStock(anyString(), anyMap())).thenReturn(Result.success("ok"));

        spied.cancelOrder(1L, 7L);

        InOrder inOrder = inOrder(stockRpcService, spied);
        inOrder.verify(stockRpcService).releaseStock("NO1", Collections.singletonMap(5L, 2));
        inOrder.verify(spied).updateById(order);
        assertEquals(2, order.getStatus());
    }

    @Test
    void releaseFailureFailsTheCancelAndLeavesOrderPending() {
        orderHasItem(5L, 2);
        when(stockRpcService.releaseStock(anyString(), anyMap())).thenReturn(Result.error("busy"));

        assertThrows(ServiceException.class, () -> spied.cancelOrder(1L, 7L));

        verify(spied, never()).updateById(any(Order.class));
        assertEquals(0, order.getStatus());
    }

    @Test
    void orderWithoutLinesStillCancelsButSkipsRelease() {
        when(orderItemMapper.selectList(any())).thenReturn(Collections.emptyList());
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = org.mockito.Mockito.mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(ops);

        spied.cancelOrder(1L, 7L);

        verify(stockRpcService, never()).releaseStock(anyString(), anyMap());
        assertEquals(2, order.getStatus());
    }
}

package com.seckill.order.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.seckill.common.core.Result;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.exception.ServiceException;
import com.seckill.order.entity.Order;
import com.seckill.order.service.impl.OrderServiceImpl;
import com.seckill.order.timeout.OrderTimeoutScheduler;
import com.seckill.rpc.api.product.ProductRpcService;
import com.seckill.rpc.api.stock.StockRpcService;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.PlatformTransactionManager;

/** 购物车下单与单商品秒杀订单一样：订单落库后要安排 30 分钟超时取消。 */
@ExtendWith(MockitoExtension.class)
class CartOrderSchedulesTimeoutTest {

    @Mock
    private ProductRpcService productRpcService;
    @Mock
    private StockRpcService stockRpcService;
    @Mock
    private StringRedisTemplate stringRedisTemplate;
    @Mock
    private RocketMQTemplate rocketMQTemplate;
    @Mock
    private OrderTimeoutScheduler orderTimeoutScheduler;
    @Mock
    private PlatformTransactionManager transactionManager;
    @InjectMocks
    private OrderServiceImpl service;

    private OrderServiceImpl spied;
    private final List<Map<String, Object>> lines = Collections.singletonList(line());

    private static Map<String, Object> line() {
        Map<String, Object> m = new HashMap<>();
        m.put("productId", 5L);
        m.put("num", 2);
        return m;
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        service.setPlatformTransactionManager(transactionManager);
        spied = spy(service);
        ProductDTO p = new ProductDTO();
        p.setPrice(new BigDecimal("10.00"));
        lenient().when(productRpcService.getById(5L)).thenReturn(Result.success(p));
        lenient().when(stockRpcService.deductStockFromRedis(anyLong(), any())).thenReturn(Result.success("ok"));
        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(mock(ValueOperations.class));
    }

    @Test
    void schedulesTimeoutOnceWithTheSavedOrderId() {
        doAnswer(inv -> {
            ((Order) inv.getArgument(0)).setId(42L);
            return true;
        }).when(spied).save(any(Order.class));

        spied.createFromCart(7L, lines);

        verify(orderTimeoutScheduler).schedule(anyString(), eq(42L), eq(7L));
    }

    @Test
    void failedOrderInsertSchedulesNoTimeout() {
        doThrow(new IllegalStateException("db down")).when(spied).save(any(Order.class));

        assertThrows(ServiceException.class, () -> spied.createFromCart(7L, lines));

        verifyNoInteractions(orderTimeoutScheduler);
    }
}

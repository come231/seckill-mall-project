package com.seckill.order.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seckill.common.constant.RedisConstant;
import com.seckill.common.core.Result;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.exception.ServiceException;
import com.seckill.order.service.impl.OrderServiceImpl;
import com.seckill.order.timeout.OrderTimeoutScheduler;
import com.seckill.rpc.api.product.ProductRpcService;
import com.seckill.rpc.api.stock.StockRpcService;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.transaction.PlatformTransactionManager;

/** 购物车多商品预扣库存：第 N 件失败时，必须逆序调用 rollbackStock.lua 归还前 N-1 件库存。 */
@ExtendWith(MockitoExtension.class)
class CartPreDeductRollbackTest {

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

    private static Map<String, Object> line(long productId, int num) {
        Map<String, Object> m = new HashMap<>();
        m.put("productId", productId);
        m.put("num", num);
        return m;
    }

    private static ProductDTO product(String price) {
        ProductDTO p = new ProductDTO();
        p.setPrice(new BigDecimal(price));
        return p;
    }

    @BeforeEach
    void setUp() {
        service.setPlatformTransactionManager(transactionManager);
        lenient().when(productRpcService.getById(101L)).thenReturn(Result.success(product("10.00")));
        lenient().when(productRpcService.getById(102L)).thenReturn(Result.success(product("20.00")));
        lenient().when(productRpcService.getById(103L)).thenReturn(Result.success(product("30.00")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void thirdItemFailsRollsBackFirstTwoInReverseOrder() {
        when(stockRpcService.deductStockFromRedis(101L, 2)).thenReturn(Result.success("ok"));
        when(stockRpcService.deductStockFromRedis(102L, 3)).thenReturn(Result.success("ok"));
        when(stockRpcService.deductStockFromRedis(103L, 1)).thenReturn(Result.error("库存不足"));
        when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(1L);

        List<Map<String, Object>> lines = Arrays.asList(line(101L, 2), line(102L, 3), line(103L, 1));
        ServiceException ex = assertThrows(ServiceException.class, () -> service.createFromCart(7L, lines));
        assertEquals("库存扣减失败", ex.getMessage());

        InOrder order = inOrder(stringRedisTemplate);
        order.verify(stringRedisTemplate).execute(
                        any(RedisScript.class),
                        eq(Collections.singletonList(RedisConstant.SECKILL_STOCK + 102L)),
                        eq("3"));
        order.verify(stringRedisTemplate).execute(
                        any(RedisScript.class),
                        eq(Collections.singletonList(RedisConstant.SECKILL_STOCK + 101L)),
                        eq("2"));
        order.verifyNoMoreInteractions();
        verifyNoInteractions(orderTimeoutScheduler, rocketMQTemplate);
    }

    @Test
    @SuppressWarnings("unchecked")
    void thirdItemThrowsRpcExceptionStillRollsBackFirstTwoInReverseOrder() {
        when(stockRpcService.deductStockFromRedis(101L, 1)).thenReturn(Result.success("ok"));
        when(stockRpcService.deductStockFromRedis(102L, 4)).thenReturn(Result.success("ok"));
        when(stockRpcService.deductStockFromRedis(103L, 2)).thenThrow(new RuntimeException("dubbo timeout"));
        when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(1L);

        List<Map<String, Object>> lines = Arrays.asList(line(101L, 1), line(102L, 4), line(103L, 2));
        assertThrows(ServiceException.class, () -> service.createFromCart(7L, lines));

        InOrder order = inOrder(stringRedisTemplate);
        order.verify(stringRedisTemplate).execute(
                        any(RedisScript.class),
                        eq(Collections.singletonList(RedisConstant.SECKILL_STOCK + 102L)),
                        eq("4"));
        order.verify(stringRedisTemplate).execute(
                        any(RedisScript.class),
                        eq(Collections.singletonList(RedisConstant.SECKILL_STOCK + 101L)),
                        eq("1"));
        order.verifyNoMoreInteractions();
    }

    @Test
    void firstItemFailsTriggersNoRollback() {
        when(stockRpcService.deductStockFromRedis(101L, 2)).thenReturn(Result.error("库存不足"));

        List<Map<String, Object>> lines = Arrays.asList(line(101L, 2), line(102L, 3));
        assertThrows(ServiceException.class, () -> service.createFromCart(7L, lines));

        verifyNoInteractions(stringRedisTemplate);
    }

    @Test
    @SuppressWarnings("unchecked")
    void singleRollbackFailureDoesNotStopRemainingRollbacks() {
        when(stockRpcService.deductStockFromRedis(101L, 2)).thenReturn(Result.success("ok"));
        when(stockRpcService.deductStockFromRedis(102L, 3)).thenReturn(Result.success("ok"));
        when(stockRpcService.deductStockFromRedis(103L, 1)).thenReturn(Result.error("库存不足"));
        when(stringRedisTemplate.execute(
                        any(RedisScript.class),
                        eq(Collections.singletonList(RedisConstant.SECKILL_STOCK + 102L)),
                        eq("3")))
                .thenThrow(new RuntimeException("redis blip"));
        when(stringRedisTemplate.execute(
                        any(RedisScript.class),
                        eq(Collections.singletonList(RedisConstant.SECKILL_STOCK + 101L)),
                        eq("2")))
                .thenReturn(1L);

        List<Map<String, Object>> lines = Arrays.asList(line(101L, 2), line(102L, 3), line(103L, 1));
        assertThrows(ServiceException.class, () -> service.createFromCart(7L, lines));

        InOrder order = inOrder(stringRedisTemplate);
        order.verify(stringRedisTemplate).execute(
                        any(RedisScript.class),
                        eq(Collections.singletonList(RedisConstant.SECKILL_STOCK + 102L)),
                        eq("3"));
        order.verify(stringRedisTemplate).execute(
                        any(RedisScript.class),
                        eq(Collections.singletonList(RedisConstant.SECKILL_STOCK + 101L)),
                        eq("2"));
        order.verifyNoMoreInteractions();
    }
}

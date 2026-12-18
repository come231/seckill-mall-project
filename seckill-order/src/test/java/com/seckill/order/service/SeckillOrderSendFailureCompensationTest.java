package com.seckill.order.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seckill.common.core.Result;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.exception.ServiceException;
import com.seckill.order.service.impl.OrderServiceImpl;
import com.seckill.rpc.api.product.ProductRpcService;
import com.seckill.rpc.api.stock.StockRpcService;
import java.math.BigDecimal;
import java.util.Collections;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SeckillOrderSendFailureCompensationTest {

    @Mock
    private ProductRpcService productRpcService;
    @Mock
    private StockRpcService stockRpcService;
    @Mock
    private RocketMQTemplate rocketMQTemplate;
    @Spy
    @InjectMocks
    private OrderServiceImpl service;

    @BeforeEach
    void setUpProductAndRedisStock() {
        ProductDTO product = new ProductDTO();
        product.setId(1L);
        product.setPrice(new BigDecimal("100.00"));
        product.setSeckillPrice(new BigDecimal("80.00"));
        when(productRpcService.getById(1L)).thenReturn(Result.success(product));
        when(stockRpcService.deductStockFromRedis(1L, 2)).thenReturn(Result.success("ok"));
    }

    @Test
    void returnsRedisStockWhenHalfMessageFailsBeforeOrderCreation() {
        doReturn(false).when(service).existsByOrderNo(anyString());
        when(rocketMQTemplate.sendMessageInTransaction(anyString(), any(), any()))
            .thenThrow(new IllegalStateException("broker unavailable"));

        assertThrows(ServiceException.class, () -> service.createSeckillOrder(7L, 1L, 2));

        verify(stockRpcService).returnRedisStock(Collections.singletonMap(1L, 2));
    }

    @Test
    void doesNotReturnRedisStockWhenLocalTransactionAlreadyCreatedOrder() {
        doReturn(true).when(service).existsByOrderNo(anyString());
        when(rocketMQTemplate.sendMessageInTransaction(anyString(), any(), any()))
            .thenThrow(new IllegalStateException("commit response lost"));

        assertThrows(ServiceException.class, () -> service.createSeckillOrder(7L, 1L, 2));

        verify(stockRpcService, never()).returnRedisStock(any());
    }
}

package com.seckill.order.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.seckill.common.dto.OrderCreateTxArg;
import com.seckill.order.service.impl.OrderServiceImpl;
import com.seckill.rpc.api.stock.StockRpcService;
import java.util.Collections;
import java.util.LinkedHashMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 下单事务失败时：DB 库存还没被异步消费者扣过，只能回补 Redis 预扣，不能走 DB+Redis 的 returnStock。 */
@ExtendWith(MockitoExtension.class)
class ReturnRedisStockForTxTest {

    @Mock
    private StockRpcService stockRpcService;
    @InjectMocks
    private OrderServiceImpl service;

    @Test
    void singleOrderReturnsRedisOnly() {
        service.returnRedisStockForTx(OrderCreateTxArg.single("NO1", 7L, 1L, 2, null));

        verify(stockRpcService).returnRedisStock(Collections.singletonMap(1L, 2));
        verify(stockRpcService, never()).releaseStock(any(), any());
    }

    @Test
    void cartOrderReturnsAllMergedLinesInOneRedisCall() {
        LinkedHashMap<Long, Integer> merged = new LinkedHashMap<>();
        merged.put(1L, 2);
        merged.put(2L, 5);

        service.returnRedisStockForTx(OrderCreateTxArg.cart("NO2", 7L, merged, null, null));

        verify(stockRpcService).returnRedisStock(merged);
        verify(stockRpcService, never()).releaseStock(any(), any());
    }

    @Test
    void nullOrKindlessArgIsIgnored() {
        service.returnRedisStockForTx(null);
        service.returnRedisStockForTx(new OrderCreateTxArg());

        verifyNoInteractions(stockRpcService);
    }
}

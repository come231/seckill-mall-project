package com.seckill.stock.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seckill.stock.entity.Stock;
import com.seckill.stock.service.StockService;
import com.seckill.stock.task.StockCheckTask.Drift;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/** 对账任务：只检测不写库；在途差额（Redis 比 MySQL 少）是正常状态，不能被当成错误"修复"。 */
@ExtendWith(MockitoExtension.class)
class StockCheckTaskTest {

    @Mock
    private StockService stockService;
    @Mock
    private StringRedisTemplate stringRedisTemplate;
    @Mock
    private ValueOperations<String, String> ops;
    @InjectMocks
    private StockCheckTask task;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(stringRedisTemplate.opsForValue()).thenReturn(ops);
    }

    private static Stock stock(long productId, int stockNum, Integer seckill) {
        Stock s = new Stock();
        s.setProductId(productId);
        s.setStockNum(stockNum);
        s.setSeckillStock(seckill);
        return s;
    }

    private void redisHas(long productId, String value) {
        when(ops.get("seckill:stock:" + productId)).thenReturn(value);
    }

    @Test
    void inFlightGapIsNormalAndNeverRewritesTheDatabase() {
        // DB 秒杀库存 100，Redis 已预扣到 90：10 件还在消息队列里，这是正常状态
        Stock s = stock(1L, 500, 100);
        redisHas(1L, "90");
        when(stockService.list()).thenReturn(Arrays.asList(s));

        task.checkRedisAndMysqlStock();

        verify(stockService, never()).updateById(any());
        assertEquals(500, s.getStockNum(), "stock_num 不能被改");
        assertEquals(Drift.OK, task.check(s));
    }

    @Test
    void redisAheadOfDbIsFlaggedAsOversellRiskButNotAutoFixed() {
        Stock s = stock(1L, 500, 100);
        redisHas(1L, "130");

        assertEquals(Drift.REDIS_AHEAD_OF_DB, task.check(s));
        verify(stockService, never()).updateById(any());
    }

    @Test
    void largeGapIsReportedAsBacklog() {
        Stock s = stock(1L, 5000, 5000);
        redisHas(1L, "100"); // 差 4900 > 默认阈值 1000

        assertEquals(Drift.BACKLOG, task.check(s));
    }

    @Test
    void productNotWarmedIntoRedisIsIgnored() {
        redisHas(1L, null);

        assertEquals(Drift.OK, task.check(stock(1L, 10, 10)));
    }

    @Test
    void badRowDoesNotStopTheRest() {
        Stock bad = stock(1L, 10, 10);
        Stock good = stock(2L, 10, 10);
        redisHas(1L, "not-a-number");
        redisHas(2L, "10");
        when(stockService.list()).thenReturn(Arrays.asList(bad, good));

        task.checkRedisAndMysqlStock();

        verify(ops).get("seckill:stock:2");
    }
}

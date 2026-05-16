package com.seckill.stock.task;

import com.seckill.stock.entity.Stock;
import com.seckill.stock.service.StockService;
import java.util.List;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class StockCheckTask {

    @Resource
    private StockService stockService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    /** 每 5 分钟执行一次库存校对 修复：Redis扣了，但MySQL没扣/少扣的问题 */
    @Scheduled(cron = "0 0/5 * * * ?")
    public void checkRedisAndMysqlStock() {
        log.info("===== 开始执行库存对账定时任务 =====");

        // 1. 查询所有商品库存
        List<Stock> stockList = stockService.list();
        if (stockList == null || stockList.isEmpty()) {
            return;
        }

        for (Stock stock : stockList) {
            Long productId = stock.getProductId();
            String redisKey = "seckill:stock:" + productId; // 换成你自己的 Redis key

            try {
                // 2. 取出 Redis 库存
                String redisStockStr = stringRedisTemplate.opsForValue().get(redisKey);
                if (redisStockStr == null) {
                    continue;
                }

                int redisStock = Integer.parseInt(redisStockStr);
                int mysqlStock = stock.getStockNum();
                int mysqlSeckillStock = stock.getSeckillStock() != null ? stock.getSeckillStock() : 0;

                // 3. 核心逻辑：
                // 因为 Redis 是真实已售，MySQL 少扣了
                // 所以用【MySQL库存 = 真实库存 - (Redis已扣的量)】
                int realStock = mysqlStock - (mysqlSeckillStock - redisStock);

                if (realStock != mysqlStock) {
                    log.warn(
                                    "商品{}库存不一致！Redis:{}, MySQL:{}, 修正为:{}", productId, redisStock, mysqlStock,
                                    realStock);

                    // 4. 自动修复 MySQL 库存
                    stock.setStockNum(realStock);
                    stockService.updateById(stock);
                }

            } catch (Exception e) {
                log.error("商品{}库存校对异常", productId, e);
            }
        }

        log.info("===== 库存对账定时任务执行完毕 =====");
    }
}

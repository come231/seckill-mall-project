package com.seckill.stock.task;

import com.seckill.common.constant.RedisConstant;
import com.seckill.stock.entity.Stock;
import com.seckill.stock.service.StockService;
import java.util.List;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Redis 预扣库存与 MySQL 秒杀库存的<b>对账（只检测、不写库）</b>。
 *
 * <p>不变量：预热时 Redis 的初始值就是 MySQL 的 {@code seckill_stock}；下单先扣 Redis，再由库存消费者异步扣
 * MySQL。所以正常情况下恒有 {@code Redis <= MySQL.seckill_stock}，差额就是"已预扣、MySQL 还没扣"的在途订单。
 *
 * <ul>
 * <li>{@code Redis > MySQL}：不该出现——说明 Redis 被多还了（或 MySQL 被多扣），继续卖会超卖，打 ERROR；</li>
 * <li>{@code MySQL - Redis} 超过阈值：在途订单堆积，库存消费者可能卡住，打 WARN；</li>
 * <li>其余视为正常。</li>
 * </ul>
 *
 * <p>以前这里会把差额从 {@code stock_num} 里再减一次并整行写回，把正常的在途差额当成错误"修复"，
 * 每 5 分钟就改坏一次库存，且和异步扣减的原子 UPDATE 互相覆盖，所以不再自动修复，只告警由人处理。
 */
@Slf4j
@Component
public class StockCheckTask {

    public enum Drift {
        OK, REDIS_AHEAD_OF_DB, BACKLOG
    }

    @Resource
    private StockService stockService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    /** 在途差额超过多少视为堆积 */
    @Value("${seckill.stock.check.backlog-warn-gap:1000}")
    private int backlogWarnGap = 1000;

    @Scheduled(cron = "0 0/5 * * * ?")
    public void checkRedisAndMysqlStock() {
        log.info("===== 开始执行库存对账定时任务（只检测） =====");
        List<Stock> stockList = stockService.list();
        if (stockList == null || stockList.isEmpty()) {
            return;
        }
        for (Stock stock : stockList) {
            try {
                check(stock);
            } catch (Exception e) {
                log.error("商品{}库存校对异常", stock.getProductId(), e);
            }
        }
        log.info("===== 库存对账定时任务执行完毕 =====");
    }

    /** 对账一个商品；Redis 里没有该商品的库存键（没预热过）视为正常。 */
    Drift check(Stock stock) {
        String raw = stringRedisTemplate.opsForValue().get(RedisConstant.SECKILL_STOCK + stock.getProductId());
        if (raw == null) {
            return Drift.OK;
        }
        int redis = Integer.parseInt(raw);
        int db = stock.getSeckillStock() != null ? stock.getSeckillStock() : 0;
        if (redis > db) {
            log.error("商品{}库存异常：Redis({}) 大于 MySQL 秒杀库存({})，有超卖风险，请人工核对", stock.getProductId(), redis, db);
            return Drift.REDIS_AHEAD_OF_DB;
        }
        int gap = db - redis;
        if (gap > backlogWarnGap) {
            log.warn("商品{}在途订单堆积：Redis({}) 比 MySQL 秒杀库存({}) 少 {}，库存消费者可能卡住",
                stock.getProductId(), redis, db, gap);
            return Drift.BACKLOG;
        }
        return Drift.OK;
    }
}

package com.seckill.stock.LoadRunner;

import com.seckill.common.constant.RedisConstant;
import com.seckill.common.util.BeanConvertUtils;
import com.seckill.common.util.RedisUtil;
import com.seckill.common.vo.ProductVo;
import com.seckill.stock.service.StockService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * @author 杨
 * @version 1.0
 * @date 2026/5/9 10:43
 * @description TODO: 提前缓存热点数据
 */
@Slf4j
@Component
public class CacheLoadRunner implements CommandLineRunner {
    @Resource
    private StockService stockService;
    @Resource
    private RedisUtil redisUtil;
    @Override
    public void run(String... args) {
        String key= RedisConstant.SECKILL_STOCK;
        log.info("商品缓存预热开始...");
        // 缓存所有商品秒杀库存
        stockService.list().forEach(stock -> {
            redisUtil.set(key+stock.getProductId(),stock.getSeckillStock(),RedisConstant.EXPIRE, TimeUnit.MINUTES);
        });
        log.info("商品缓存预热结束...");
    }
}

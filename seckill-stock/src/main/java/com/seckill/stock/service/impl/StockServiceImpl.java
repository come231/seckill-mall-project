package com.seckill.stock.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.seckill.common.constant.GlobalConstant;
import com.seckill.common.constant.RedisConstant;
import com.seckill.common.core.Result;
import com.seckill.common.exception.ServiceException;
import com.seckill.common.util.ExponentialBackoffUtil;
import com.seckill.common.util.RedisUtil;
import com.seckill.common.util.RedissonUtil;
import com.seckill.stock.entity.Stock;
import com.seckill.rpc.api.order.OrderRpcService;
import org.apache.dubbo.config.annotation.DubboReference;
import com.seckill.stock.mapper.StockMapper;
import com.seckill.stock.service.StockService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * 库存服务实现类
 * 处理库存扣减、预热、归还等核心业务
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 库存业务实现类
 */
@Slf4j
@Service
public class StockServiceImpl extends ServiceImpl<StockMapper, Stock> implements StockService {

    @Autowired
    private RedissonUtil redissonUtil;

    @Autowired
    private RedisUtil redisUtil;

    @DubboReference
    private OrderRpcService orderRpcService;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    private TransactionTemplate transactionTemplate;

    @Autowired
    public void setPlatformTransactionManager(PlatformTransactionManager transactionManager) {
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // Lua脚本：原子性扣减Redis库存
    private static final String DEDUCT_STOCK_SCRIPT = "local stock = redis.call('get', KEYS[1]) "
                    + "if stock == false or stock == nil then "
                    + "    return -1 "
                    + "end "
                    + "local stockNum = tonumber(stock) "
                    + "local deductNum = tonumber(ARGV[1]) "
                    + "if stockNum == nil then "
                    + "    return -2 "
                    + "end "
                    + "if deductNum == nil then "
                    + "    return -3 "
                    + "end "
                    + "if stockNum >= deductNum then "
                    + "    redis.call('decrby', KEYS[1], deductNum) "
                    + "    return 1 "
                    + "else "
                    + "    return 0 "
                    + "end";

    /**
     * description TODO: 扣减数据库库存（原子操作）
     *
     * @param productId
     *            商品ID
     * @param count
     *            扣减数量
     * @return true-扣减成功，false-扣减失败
     */
    @Override
    @Transactional
    public boolean deductStock(String OrderNo,Long productId, Integer count) {
        Result result=orderRpcService.getOrderByOrderNo(OrderNo);
        try {
                Map<String,Object> map= (Map<String, Object>) result.getData();
                if((Integer) map.get("stock")!=0){
                    log.warn("订单已扣减，请勿重复扣减 orderNo={}", OrderNo);
                    return false;
                }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        int rows = baseMapper.deductStockAtom(productId, count);
        return rows > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deductCartOrderLine(String orderNo, Long userId, Long productId, Integer count) {
        if (orderNo == null || productId == null || count == null || count <= 0) {
            log.warn("购物车库存消息参数无效 orderNo={} productId={} count={}", orderNo, productId, count);
            return true;
        }
        String doneKey = RedisConstant.ORDER_STOCK_LINE_PROCESSED + orderNo + ":" + productId;
        if (Boolean.TRUE.equals(redisUtil.hasKey(doneKey))) {
            log.debug("购物车行库存已处理，跳过 orderNo={} productId={}", orderNo, productId);
            return true;
        }
        String lockKey = RedisConstant.LOCK_STOCK_DEDUCT_MSG + orderNo + ":" + productId;
        boolean locked = redissonUtil.tryLock(lockKey, 0, TimeUnit.SECONDS);
        if (!locked) {
            log.info("购物车行库存处理加锁失败，稍后重试 orderNo={} productId={}", orderNo, productId);
            return false;
        }
        try {
            if (Boolean.TRUE.equals(redisUtil.hasKey(doneKey))) {
                return true;
            }
            Result<?> orderRes = orderRpcService.getOrderByOrderNo(orderNo);
            if (orderRes == null || orderRes.getCode() != 200 || orderRes.getData() == null) {
                log.warn("购物车扣库存前订单暂不可见，稍后重试 orderNo={}", orderNo);
                return false;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> od = (Map<String, Object>) orderRes.getData();
            Object st = od.get("status");
            if (st != null && Integer.parseInt(st.toString()) != 0) {
                log.info("订单已非待支付，跳过扣库存 orderNo={} status={}", orderNo, st);
                redisUtil.set(doneKey, "1", RedisConstant.LOCK_EXPIRE_HOURS, TimeUnit.HOURS);
                return true;
            }
            int rows = baseMapper.deductStockAtom(productId, count);
            if (rows > 0) {
                redisUtil.set(doneKey, "1", RedisConstant.LOCK_EXPIRE_HOURS, TimeUnit.HOURS);
                log.info("购物车行 DB 库存扣减成功 orderNo={} productId={} count={}", orderNo, productId, count);
                return true;
            }
            log.warn("购物车行 DB 库存不足 orderNo={} productId={} count={}", orderNo, productId, count);
            if (userId != null) {
                orderRpcService.cancelOrderByStock(orderNo, userId);
            }
            redisUtil.set(doneKey, "0", RedisConstant.LOCK_EXPIRE_HOURS, TimeUnit.HOURS);
            return true;
        } finally {
            redissonUtil.unlock(lockKey);
        }
    }

    @Override
    public void processCartStockDeductBatch(String orderNo, Long userId, List<Map<String, Object>> items) {
        if (orderNo == null || items == null || items.isEmpty()) {
            return;
        }
        String doneKey = RedisConstant.ORDER_STOCK_CART_BATCH_DONE + orderNo;
        if (Boolean.TRUE.equals(redisUtil.hasKey(doneKey))) {
            log.info("购物车整单 DB 扣减已处理，跳过 orderNo={}", orderNo);
            return;
        }
        String lockKey = RedisConstant.LOCK_STOCK_DEDUCT_MSG + orderNo;
        if (!redissonUtil.tryLock(lockKey, 0, TimeUnit.SECONDS)) {
            throw new ServiceException("RETRY_LOCK_BUSY");
        }
        try {
            if (Boolean.TRUE.equals(redisUtil.hasKey(doneKey))) {
                return;
            }
            Result<?> orderRes = orderRpcService.getOrderByOrderNo(orderNo);
            if (orderRes == null || orderRes.getCode() != 200 || orderRes.getData() == null) {
                throw new ServiceException("RETRY_ORDER_NOT_VISIBLE");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> od = (Map<String, Object>) orderRes.getData();
            Object st = od.get("status");
            if (st != null && Integer.parseInt(st.toString()) != 0) {
                log.info("订单已非待支付，跳过整单扣库存 orderNo={} status={}", orderNo, st);
                redisUtil.set(doneKey, "1", RedisConstant.LOCK_EXPIRE_HOURS, TimeUnit.HOURS);
                return;
            }
            try {
                transactionTemplate.executeWithoutResult(status -> deductCartOrderLinesInOneTransaction(items));
                redisUtil.set(doneKey, "1", RedisConstant.LOCK_EXPIRE_HOURS, TimeUnit.HOURS);
                log.info("购物车整单 DB 库存扣减成功 orderNo={} 行数={}", orderNo, items.size());
            } catch (Exception ex) {
                log.error("购物车整单 DB 扣减失败，整单回滚并关单、归还 Redis 预扣 orderNo={}", orderNo, ex);
                if (userId != null) {
                    try {
                        orderRpcService.cancelOrderByStock(orderNo, userId);
                    } catch (Exception c) {
                        log.error("库存失败后关单异常 orderNo={}", orderNo, c);
                    }
                }
                for (Map<String, Object> item : items) {
                    try {
                        Long productId = Long.valueOf(item.get("productId").toString());
                        Integer num = Integer.valueOf(item.get("num").toString());
                        returnStockToRedis(productId, num);
                    } catch (Exception r) {
                        log.error("归还 Redis 预扣失败 orderNo={} item={}", orderNo, item, r);
                    }
                }
            }
        } finally {
            redissonUtil.unlock(lockKey);
        }
    }

    /**
     * 在同一 Spring 事务中，对订单商品列表逐行循环调用 DB 原子扣减；任一行失败抛异常触发整单回滚。
     */
    private void deductCartOrderLinesInOneTransaction(List<Map<String, Object>> items) {
        for (Map<String, Object> item : items) {
            Long productId = Long.valueOf(item.get("productId").toString());
            Integer num = Integer.valueOf(item.get("num").toString());
            int rows = baseMapper.deductStockAtom(productId, num);
            if (rows <= 0) {
                throw new ServiceException("库存不足 productId=" + productId);
            }
        }
    }

    /**
     * description TODO: 批量扣减库存（事务内）
     *
     * @param items
     *            商品列表
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deductStockBatchInTransaction(List<Map<String, Object>> items) {
        for (Map<String, Object> item : items) {
            Long productId = Long.valueOf(item.get("productId").toString());
            Integer num = Integer.valueOf(item.get("num").toString());
            int rows = baseMapper.deductStockAtom(productId, num);
            if (rows <= 0) {
                throw new ServiceException("数据库库存不足");
            }
        }
    }

    /**
     * description TODO: 加锁扣减库存
     *
     * @param productId
     *            商品ID
     * @param count
     *            扣减数量
     * @return true-扣减成功，false-扣减失败
     */
    @Override
    public boolean deductStockWithLock(String orderNo,Long productId, Integer count) {
        String lockKey = RedisConstant.LOCK_KEY + "stock:" + productId;
        boolean locked = redissonUtil.tryLock(lockKey, 0, TimeUnit.SECONDS);
        if (!locked) {
            return false;
        }
        try {
            return deductStock(orderNo,productId, count);
        } finally {
            redissonUtil.unlock(lockKey);
        }
    }

    /**
     * description TODO: Redis预扣减库存（秒杀核心，Lua脚本保证原子性）
     *
     * @param productId
     *            商品ID
     * @param count
     *            扣减数量
     * @return true-扣减成功，false-扣减失败
     */
    @Override
    public boolean deductStockFromRedis(Long productId, Integer count) {
        //拼接商品库存key
        String stockKey = RedisConstant.SECKILL_STOCK + productId;
        log.debug("Redis 扣减库存 productId={} count={} key={}", productId, count, stockKey);

        DefaultRedisScript<Long> script = new DefaultRedisScript<>(DEDUCT_STOCK_SCRIPT, Long.class);

        for (int i = 0; i < GlobalConstant.MAX_COUNT; i++) {
            String countStr = String.valueOf(count);
            Long result = stringRedisTemplate.execute(script, Arrays.asList(stockKey), countStr);

            if (result == null) {
                log.error("Redis Lua 扣减返回 null productId={} key={}", productId, stockKey);
                return false;
            }
            int resultCode = result.intValue();
            log.debug("Redis 扣减脚本结果 code={} productId={} attempt={}", resultCode, productId, i + 1);

            switch (resultCode) {
                case 1 :
                    return true;
                case 0 :
                    log.debug("Redis 库存不足 productId={}", productId);
                    return false;
                case -1 :
                    if (i == 0) {
                        Result warmResult = warmStock(productId);
                        if (warmResult.getCode() != 200) {
                            log.warn("库存预热失败，无法扣减 Redis productId={}", productId);
                            return false;
                        }
                        continue;
                    }
                    log.warn("Redis 预热后仍无库存键 productId={}", productId);
                    return false;
                case -2 :
                    String currentStock = stringRedisTemplate.opsForValue().get(stockKey);
                    log.error("Redis 库存值非数字 stockKey={} raw={}", stockKey, currentStock);
                    return false;
                case -3 :
                    log.error("扣减数量参数无效 countStr={} productId={}", countStr, productId);
                    return false;
                default :
                    log.error("Redis 扣减未知返回码 code={} productId={}", resultCode, productId);
                    return false;
            }
        }

        return false;
    }

    /**
     * description TODO: 库存预热（DB -> Redis）
     * 热点key用互斥+双检，避免过期瞬间大量线程打穿DB；TTL加随机抖动分散过期点
     *
     * @param productId
     *            商品ID
     * @return 预热结果
     */
    @Override
    public Result warmStock(Long productId) {
        String stockKey = RedisConstant.SECKILL_STOCK + productId;
        String nullKey = RedisConstant.SECKILL_STOCK_NULL + productId;

        // 空值标记：已确认过 DB 无该商品时短 TTL 防缓存穿透
        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(nullKey))) {
            return Result.error("商品库存不存在");
        }

        String existing = stringRedisTemplate.opsForValue().get(stockKey);
        if (existing != null) {
            return Result.success("库存预热成功");
        }

        String warmLock = RedisConstant.LOCK_STOCK_WARM + productId;
        // 多实例/高并发下仅一线程对同一商品从 DB 加载库存到 Redis，避免缓存击穿
        boolean locked = redissonUtil.tryLock(warmLock, 0, TimeUnit.SECONDS);
        if (!locked) {
            // 他线程持有锁时：按指数退避等待并多次双检，等对方写完 Redis
            int maxSpins = GlobalConstant.MAX_COUNT;
            for (int attempt = 1; attempt <= maxSpins; attempt++) {
                log.warn("抢锁失败，重试={}",attempt);
                long waitMs = ExponentialBackoffUtil.calculateWaitTime(attempt, 20L, 500L);
                try {
                    Thread.sleep(waitMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return Result.error("系统繁忙，请重试");
                }
                existing = stringRedisTemplate.opsForValue().get(stockKey);
                if (existing != null) {
                    return Result.success("库存预热成功");
                }
            }
            return Result.error("系统繁忙，请重试");
        }
        try {
            existing = stringRedisTemplate.opsForValue().get(stockKey);
            if (existing != null) {
                return Result.success("库存预热成功");
            }

            Stock stock = lambdaQuery().eq(Stock::getProductId, productId).select(Stock::getSeckillStock).one();
            if (stock == null) {
                log.warn("库存预热失败，DB 无记录 productId={}", productId);
                stringRedisTemplate.opsForValue().set(nullKey, "1", 60, TimeUnit.SECONDS);
                return Result.error("商品库存不存在");
            }

            int seckillStock = stock.getSeckillStock();

            log.debug("库存预热 productId={} key={} qty={}", productId, stockKey, seckillStock);
            int ttlSec = 86400 + ThreadLocalRandom.current().nextInt(0, 3600);
            stringRedisTemplate.opsForValue()
                            .set(stockKey, String.valueOf(seckillStock), ttlSec, TimeUnit.SECONDS);
            stringRedisTemplate.delete(nullKey);

            String savedStock = stringRedisTemplate.opsForValue().get(stockKey);
            if (savedStock != null) {
                log.info("库存预热成功 productId={} redisQty={} ttlSec={}", productId, savedStock, ttlSec);
                return Result.success("库存预热成功");
            }
            log.error("库存预热写入后读取为空 productId={}", productId);
            return Result.error("库存预热失败");
        } finally {
            redissonUtil.unlock(warmLock);
        }
    }

    /**
     * description TODO: 批量库存预热
     *
     * @return 预热结果
     */
    @Override
    public Result warmAllStock() {
        List<Stock> stocks = list();
        for (Stock stock : stocks) {
            if (stock.getSeckillStock() != null && stock.getSeckillStock() > 0) {
                warmStock(stock.getProductId());
            }
        }
        return Result.success("批量库存预热完成");
    }

    /**
     * description TODO: 获取Redis库存
     *
     * @param productId
     *            商品ID
     * @return 库存结果
     */
    @Override
    public Result getRedisStock(Long productId) {
        String stockKey = RedisConstant.SECKILL_STOCK + productId;
        String stock = stringRedisTemplate.opsForValue().get(stockKey);
        if (stock == null) {
            warmStock(productId);
            stock = stringRedisTemplate.opsForValue().get(stockKey);
        }
        return Result.success(stock);
    }

    /**
     * description TODO: 归还库存到Redis
     *
     * @param productId
     *            商品ID
     * @param count
     *            归还数量
     */
    @Override
    public void returnStockToRedis(Long productId, Integer count) {
        String stockKey = RedisConstant.SECKILL_STOCK + productId;
        if (stringRedisTemplate.hasKey(stockKey)) {
            stringRedisTemplate.opsForValue().increment(stockKey, count);
        }
    }

    /**
     * description TODO: 归还库存到DB
     *
     * @param productId
     *            商品ID
     * @param count
     *            归还数量
     */
    @Override
    @Transactional
    public void returnStock(Long productId, Integer count) {
        QueryWrapper<Stock> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("product_id", productId);
        queryWrapper.select("stock_num", "seckill_stock");
        Stock stock = getOne(queryWrapper);
        if (stock != null) {
            stock.setStockNum(stock.getStockNum() + count);
            stock.setSeckillStock(stock.getSeckillStock() + count);
            lambdaUpdate().set(Stock::getStockNum, stock.getStockNum());
        }
    }

    /**
     * description TODO: 获取库存信息
     *
     * @param productId
     *            商品ID
     * @return 库存信息
     */
    @Override
    public Result getStockInfo(Long productId) {
        String stockKey = RedisConstant.SECKILL_STOCK + productId;
        if (stringRedisTemplate.hasKey(stockKey)) {
            String redisStock = stringRedisTemplate.opsForValue().get(stockKey);
            Stock stock = lambdaQuery().eq(Stock::getProductId, productId).one();
            if (stock != null && redisStock != null) {
                try {
                    stock.setStockNum(Integer.parseInt(redisStock));
                } catch (NumberFormatException e) {
                    throw new ServiceException("Redis库存数据类型错误: " + redisStock.getClass().getName());
                }
                return Result.success(stock);
            }
        }

        Stock stock = lambdaQuery().eq(Stock::getProductId, productId).one();
        if (stock == null) {
            throw new ServiceException("商品库存不存在");
        }
        return Result.success(stock);
    }

    /**
     * description TODO: 增加库存（进货）
     *
     * @param productId
     *            商品ID
     * @param num
     *            增加数量
     * @return 操作结果
     */
    @Override
    public Result addStock(Long productId, Integer num) {
        Stock stock = lambdaQuery().eq(Stock::getProductId, productId).one();
        if (stock == null) {
            return Result.error("商品库存不存在");
        }
        stock.setStockNum(stock.getStockNum() + num);
        updateById(stock);
        return Result.success("库存增加成功，当前库存：" + stock.getStockNum());
    }

    /**
     * description TODO: 增加秒杀库存
     *
     * @param productId
     *            商品ID
     * @param num
     *            增加数量
     * @return 操作结果
     */
    @Override
    public Result addSeckillStock(Long productId, Integer num) {
        Stock stock = lambdaQuery().eq(Stock::getProductId, productId).one();
        if (stock == null) {
            return Result.error("商品库存不存在");
        }
        if (stock.getSeckillStock() == null) {
            stock.setSeckillStock(0);
        }
        stock.setSeckillStock(stock.getSeckillStock() + num);
        updateById(stock);

        String stockKey = RedisConstant.SECKILL_STOCK + productId;
        if (stringRedisTemplate.hasKey(stockKey)) {
            stringRedisTemplate.opsForValue().increment(stockKey, num);
        }
        return Result.success("秒杀库存增加成功，当前秒杀库存：" + stock.getSeckillStock());
    }
}

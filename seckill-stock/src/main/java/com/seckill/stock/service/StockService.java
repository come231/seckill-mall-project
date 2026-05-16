package com.seckill.stock.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.seckill.common.core.Result;
import com.seckill.stock.entity.Stock;

import java.util.List;
import java.util.Map;

/**
 * 库存服务接口
 * 定义库存相关的业务操作
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 库存业务接口
 */
public interface StockService extends IService<Stock> {

    /**
     * description TODO: 扣减数据库库存（原子操作）
     *
     * @param productId
     *            商品ID
     * @param count
     *            扣减数量
     * @return true-扣减成功，false-扣减失败
     */
    boolean deductStock(String orderNo,Long productId, Integer count);

    /**
     * 购物车订单单行：扣减普通库存（非秒杀聚合），按 orderNo+productId 幂等。
     *
     * @return true 扣减成功或已幂等处理；false 库存不足并已触发关单
     */
    boolean deductCartOrderLine(String orderNo, Long userId, Long productId, Integer count);

    /**
     * 购物车整单：一条消息内多行，在同一数据库事务中扣减；任一行失败则整单回滚，并关单 + 归还本单 Redis 预扣。
     * 已成功处理过的订单幂等跳过。
     */
    void processCartStockDeductBatch(String orderNo, Long userId, List<Map<String, Object>> items);

    /**
     * description TODO: 批量扣减库存（事务内）
     *
     * @param items
     *            商品列表
     */
    void deductStockBatchInTransaction(List<Map<String, Object>> items);

    /**
     * description TODO: 加锁扣减库存
     *
     * @param productId
     *            商品ID
     * @param count
     *            扣减数量
     * @return true-扣减成功，false-扣减失败
     */
    boolean deductStockWithLock(String orderNo,Long productId, Integer count);

    /**
     * description TODO: Redis预扣减库存（秒杀核心，Lua脚本保证原子性）
     *
     * @param productId
     *            商品ID
     * @param count
     *            扣减数量
     * @return true-扣减成功，false-扣减失败
     */
    boolean deductStockFromRedis(Long productId, Integer count);

    /**
     * description TODO: 库存预热（DB -> Redis）
     *
     * @param productId
     *            商品ID
     * @return 预热结果
     */
    Result warmStock(Long productId);

    /**
     * description TODO: 批量库存预热
     *
     * @return 预热结果
     */
    Result warmAllStock();

    /**
     * description TODO: 获取Redis库存
     *
     * @param productId
     *            商品ID
     * @return 库存结果
     */
    Result getRedisStock(Long productId);

    /**
     * description TODO: 归还库存到Redis
     *
     * @param productId
     *            商品ID
     * @param count
     *            归还数量
     */
    void returnStockToRedis(Long productId, Integer count);

    /**
     * description TODO: 归还库存到DB
     *
     * @param productId
     *            商品ID
     * @param count
     *            归还数量
     */
    void returnStock(Long productId, Integer count);

    /**
     * description TODO: 获取库存信息
     *
     * @param productId
     *            商品ID
     * @return 库存信息
     */
    Result getStockInfo(Long productId);

    /**
     * description TODO: 增加库存（进货）
     *
     * @param productId
     *            商品ID
     * @param num
     *            增加数量
     * @return 操作结果
     */
    Result addStock(Long productId, Integer num);

    /**
     * description TODO: 增加秒杀库存
     *
     * @param productId
     *            商品ID
     * @param num
     *            增加数量
     * @return 操作结果
     */
    Result addSeckillStock(Long productId, Integer num);
}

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
     * description TODO: 获取库存信息
     *
     * @param productId
     *            商品ID
     * @return 库存信息
     */
    Result getStockInfo(Long productId);

    /**
     * 按商品ID查询库存行(只读、无副作用)。
     *
     * <p>与 {@link #getStockInfo} 的区别:{@code getStockInfo} 会把 Redis 里的实时秒杀库存
     * <b>覆盖</b>到返回值上、且库存不存在时抛 {@link com.seckill.common.exception.ServiceException};
     * 本方法只读 DB 原值、不存在时返回 {@code null}。客服报「还剩多少」要的是 DB 口径的
     * stockNum/seckillStock,不能让一次问答触发异常,所以单开这个方法。</p>
     *
     * @param productId 商品ID
     * @return 库存行;{@code null} 表示该商品还没有库存行
     */
    Stock getStockByProductId(Long productId);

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

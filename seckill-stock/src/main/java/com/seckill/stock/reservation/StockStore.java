package com.seckill.stock.reservation;

import java.util.List;

/**
 * {@link StockReservation} 的库存存储 port：MySQL 库存行 + Redis 预扣计数。
 *
 * <p>生产 adapter：{@link MysqlRedisStockStore}；测试 adapter：内存实现。
 */
public interface StockStore {

    /** 单商品原子扣减 DB（带 stock_num >= num 守卫）。false = 库存不足或无库存行。 */
    boolean deduct(Long productId, int num);

    /**
     * 同一事务内扣减多行，全部成功才提交。
     *
     * @return 第一个失败的 productId（此时整体已回滚）；全部成功返回 null
     */
    Long deductAll(List<StockReservation.Item> items);

    /** 该商品是否有库存行（只用于区分"库存不足"与"没有库存行"，给日志定性）。 */
    boolean hasStockRow(Long productId);

    /** 把已扣掉的 DB 库存加回去。 */
    void restore(Long productId, int num);

    /** 把 Redis 预扣的库存加回去。 */
    void returnRedis(Long productId, int num);
}

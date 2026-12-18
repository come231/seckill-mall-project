package com.seckill.stock.reservation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 测试用内存 adapter：db = MySQL 库存行，redis = Redis 预扣计数。 */
class InMemoryStockStore implements StockStore {

    final Map<Long, Integer> db = new HashMap<>();
    final Map<Long, Integer> redis = new HashMap<>();
    int deductCalls = 0;

    InMemoryStockStore withDb(long productId, int stock) {
        db.put(productId, stock);
        return this;
    }

    @Override
    public boolean deduct(Long productId, int num) {
        deductCalls++;
        Integer cur = db.get(productId);
        if (cur == null || cur < num) {
            return false;
        }
        db.put(productId, cur - num);
        return true;
    }

    @Override
    public Long deductAll(List<StockReservation.Item> items) {
        Map<Long, Integer> snapshot = new HashMap<>(db);
        for (StockReservation.Item item : items) {
            if (!deduct(item.productId, item.num)) {
                db.clear();
                db.putAll(snapshot); // 事务回滚
                return item.productId;
            }
        }
        return null;
    }

    @Override
    public boolean hasStockRow(Long productId) {
        return db.containsKey(productId);
    }

    @Override
    public void restore(Long productId, int num) {
        db.merge(productId, num, Integer::sum);
    }

    @Override
    public void returnRedis(Long productId, int num) {
        redis.merge(productId, num, Integer::sum);
    }
}

package com.seckill.stock.reservation;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** 测试用内存 adapter：标记 + 按订单号的互斥锁。 */
class InMemoryLedger implements ReservationLedger {

    final Map<String, String> marks = new HashMap<>();
    final Set<String> locks = new HashSet<>();

    @Override
    public String get(String orderNo) {
        return marks.get(orderNo);
    }

    @Override
    public void put(String orderNo, String mark) {
        marks.put(orderNo, mark);
    }

    @Override
    public boolean tryLock(String orderNo) {
        return locks.add(orderNo);
    }

    @Override
    public void unlock(String orderNo) {
        locks.remove(orderNo);
    }
}

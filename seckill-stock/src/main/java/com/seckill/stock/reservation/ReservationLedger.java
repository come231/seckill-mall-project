package com.seckill.stock.reservation;

/**
 * {@link StockReservation} 的对账账本 port：每张订单一条状态标记 + 一把按订单号的互斥锁。
 *
 * <p>标记取值见 {@link StockReservation#MARK_DEDUCTED} 等；没有标记返回 null。
 * 生产 adapter：{@link RedisReservationLedger}；测试 adapter：内存实现。
 */
public interface ReservationLedger {

    /** 读标记，不存在返回 null。 */
    String get(String orderNo);

    /** 写标记。 */
    void put(String orderNo, String mark);

    /** 非阻塞加锁。false = 别人正持有。 */
    boolean tryLock(String orderNo);

    void unlock(String orderNo);
}

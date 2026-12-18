package com.seckill.stock.reservation;

/** 库存不足时通知订单服务关单。生产 adapter：{@link DubboOrderCloser}。 */
public interface OrderCloser {

    /** 关闭订单（订单侧已非待支付时是无操作）。基础设施故障应抛异常。 */
    void closeForInsufficientStock(String orderNo, Long userId);
}

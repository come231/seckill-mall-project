package com.seckill.common.util;

/**
 * 分布式ID生成器
 * 订单号、唯一标识使用
 */
public class IdUtil {
    /**
     * 生成雪花算法ID
     */
    public static Long nextId() {
        return com.baomidou.mybatisplus.core.toolkit.IdWorker.getId();
    }

    /**
     * 生成订单编号
     */
    public static String getOrderNo() {
        return "ORD" + System.currentTimeMillis();
    }
}
package com.seckill.common.util;

import java.util.Random;

/**
 * 指数退避算法工具类
 * 用于分布式锁竞争失败后的重试等待时间计算
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/25
 * @description TODO: 指数退避算法工具类
 */
public class ExponentialBackoffUtil {

    private static final Random random = new Random();

    /**
     * 计算指数退避等待时间
     *
     * @param retryCount
     *            当前重试次数（从1开始）
     * @param baseIntervalMs
     *            基础间隔(ms)
     * @param maxWaitMs
     *            最大等待时间(ms)
     * @return 等待时间（ms）
     */
    public static long calculateWaitTime(int retryCount, long baseIntervalMs, long maxWaitMs) {
        if (retryCount <= 0) {
            return 0;
        }
        // 指数退避算法, 指数增长：baseIntervalMs * (2^retryCount)
        long exponent = baseIntervalMs * (1 << retryCount);
        // 随机偏移 0~50ms，防止惊群效应
        long randomOffset = random.nextInt(50);
        return Math.min(exponent + randomOffset, maxWaitMs);
    }

    /**
     * 计算指数退避等待时间（使用默认参数）
     *
     * @param retryCount
     *            当前重试次数（从1开始）
     * @return 等待时间（ms）
     */
    public static long calculateWaitTime(int retryCount) {
        // 默认参数：基础间隔100ms，最大等待1000ms
        return calculateWaitTime(retryCount, 100, 1000);
    }
}

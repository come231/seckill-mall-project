package com.seckill.common.util;

import java.util.Random;

/**
 * 缓存过期时间工具类
 * 用于防止缓存雪崩，给过期时间添加随机偏移
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/25
 * @description TODO: 防止缓存雪崩(随机时间)的工具类
 */
public class CacheExpireUtil {

    private static final Random random = new Random();

    /**
     * 计算随机过期时间（秒）
     *
     * @param baseSeconds
     *            基础过期时间(秒)
     * @param randomRange
     *            随机范围(秒)
     * @return 最终过期时间(秒)
     */
    public static long getRandomExpireTimeSeconds(long baseSeconds, int randomRange) {
        int randomOffset = random.nextInt(randomRange + 1);
        return baseSeconds + randomOffset;
    }

    /**
     * 计算随机过期时间（毫秒）
     *
     * @param baseMillis
     *            基础过期时间(毫秒)
     * @param randomRange
     *            随机范围(毫秒)
     * @return 最终过期时间(毫秒)
     */
    public static long getRandomExpireTimeMills(long baseMillis, int randomRange) {
        long randomOffset = random.nextInt(randomRange + 1);
        return baseMillis + randomOffset;
    }
}

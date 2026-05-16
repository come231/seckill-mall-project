package com.seckill.order.ratelimit;

import com.google.common.util.concurrent.RateLimiter;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 用户维度 QPS 限流（令牌桶）
 */
@Data
@Component
@ConfigurationProperties(prefix = "seckill.user-qps.rate-limit")
public class UserQpsLimiter {

    // 从配置文件读取 QPS
    private double qpsLimit;

    // key: userId, value: 独立令牌桶（自动清理，防止内存溢出）
    private final ConcurrentHashMap<Long, RateLimiter> userLimitMap = new ConcurrentHashMap<>();

    public boolean allowRequest(Long userId) {
        // 获取或创建当前用户的令牌桶
        RateLimiter rateLimiter = userLimitMap.computeIfAbsent(userId,
            id -> RateLimiter.create(qpsLimit)
        );

        // 定期清理闲置数据（简单版）
        cleanUpIdleLimiters();

        return rateLimiter.tryAcquire();
    }

    // 简单清理：防止无限膨胀
    private void cleanUpIdleLimiters() {
        if (userLimitMap.size() > 10000) {
            userLimitMap.clear();
        }
    }

}

package com.seckill.common.util;

import org.redisson.api.RBloomFilter;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Redisson 分布式锁工具类
 * 基于 Redisson 框架封装，用于解决分布式系统下的并发安全问题
 * 作用：保证多服务、多线程下共享资源的原子性操作，防止超卖、重复提交等问题
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/18
 * @description TODO: Redisson分布式锁工具类
 */
@Component
public class RedissonUtil {

    /**
     * Redisson 核心客户端，由 Spring 自动注入
     * 用于获取各种分布式锁、分布式对象
     */
    @Autowired
    private RedissonClient redissonClient;

    /**
     * 尝试获取分布式锁（推荐使用）
     * 开启看门狗机制，自动续期
     *
     * @param lockKey
     *            锁的唯一标识（如：lock:product:1001）
     * @param waitTime
     *            等待获取锁的最大时间（超时则获取失败）
     * @param unit
     *            时间单位
     * @return true-获取锁成功，false-获取锁失败
     */
    public boolean tryLock(String lockKey, long waitTime, TimeUnit unit) {
        // 获取指定 key 的分布式锁对象
        RLock lock = redissonClient.getLock(lockKey);
        try {
            // 开启看门狗机制
            // 尝试加锁：等待waitTime，上锁后自动释放（leaseTime=-1表示开启看门狗自动续期）
            return lock.tryLock(waitTime, -1, unit);
        } catch (InterruptedException e) {
            // 线程被中断时，恢复中断状态并返回失败
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * 尝试获取分布式锁（指定租约时间，不看门狗）
     *
     * @param lockKey
     *            锁的唯一标识
     * @param waitTime
     *            等待获取锁的最大时间
     * @param leaseTime
     *            锁租约时间（到期自动释放）
     * @param unit
     *            时间单位
     * @return true-获取锁成功，false-获取锁失败
     */
    public boolean tryLock(String lockKey, long waitTime, long leaseTime, TimeUnit unit) {
        RLock lock = redissonClient.getLock(lockKey);
        try {
            return lock.tryLock(waitTime, leaseTime, unit);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * 一直阻塞获取锁，直到成功
     * 注意：无超时时间，默认30秒过期，会自动续期（watchdog机制）
     *
     * @param lockKey
     *            锁key
     */
    public void lock(String lockKey) {
        RLock lock = redissonClient.getLock(lockKey);
        lock.lock();
    }

    /**
     * 阻塞获取锁，并指定锁过期时间
     * 注意：不会自动续期，时间一到自动释放
     *
     * @param lockKey
     *            锁key
     * @param leaseTime
     *            锁过期时间
     * @param unit
     *            时间单位
     */
    public void lock(String lockKey, long leaseTime, TimeUnit unit) {
        RLock lock = redissonClient.getLock(lockKey);
        lock.lock(leaseTime, unit);
    }

    /**
     * 释放分布式锁
     * 安全判断：只有当前线程持有锁时才释放
     *
     * @param lockKey
     *            锁key
     */
    public void unlock(String lockKey) {
        RLock lock = redissonClient.getLock(lockKey);
        // 判断当前线程是否持有该锁，防止解了别人的锁
        if (lock.isHeldByCurrentThread()) {
            lock.unlock();
        }
    }

    /**
     * 判断某个锁是否已经被持有（不管哪个线程）
     *
     * @param lockKey
     *            锁key
     * @return true-已被锁定，false-未锁定
     */
    public boolean isLocked(String lockKey) {
        RLock lock = redissonClient.getLock(lockKey);
        return lock.isLocked();
    }

    /**
     * 获取布隆过滤器
     *
     * @param bloomFilterKey
     *            布隆过滤器key
     * @return 布隆过滤器对象
     */
    public RBloomFilter<Long> getBloomFilter(String bloomFilterKey) {
        return redissonClient.getBloomFilter(bloomFilterKey);
    }
}

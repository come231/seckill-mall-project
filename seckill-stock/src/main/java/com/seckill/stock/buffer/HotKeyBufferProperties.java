package com.seckill.stock.buffer;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 商品消息热点缓冲器的可调参数。
 *
 * <p>配置前缀 {@code seckill.stock.hot-buffer}，示例见 application.yml。
 * 数值默认值是「本机开发可用」的量级，真实压测后按业务量调。
 */
@Data
@Component
@ConfigurationProperties(prefix = "seckill.stock.hot-buffer")
public class HotKeyBufferProperties {

    /** 总开关。关掉后 recordMessage 直接返回，但指标仍会注册（便于对比）。 */
    private boolean enabled = true;

    /**
     * 滑动窗口总长度（毫秒）。判热看的是「最近 windowMillis 内该商品收了多少条消息」。
     */
    private long windowMillis = 10_000L;

    /**
     * 窗口内的子格宽度（毫秒）。窗口被切成 windowMillis / subWindowMillis 个环形格子，
     * 每格记录其中发生的事件数。1 秒粒度是刻意的取舍：
     * 比「当前格 + 上一格」的两桶法精确得多，又不必存满 10 秒的时间戳队列。
     */
    private long subWindowMillis = 1_000L;

    /**
     * 判热阈值：滑动窗口内消息数达到该值即视为热点商品，迁移到独立小 Map。
     *
     * <p>默认 200 的含义是「该商品在最近 10 秒内被下单 200 次」（≈20 次/秒）。
     * 定得太低会把所有正常商品都判成热，失去隔离意义；太高则热 key 打满也识别不出来。
     */
    private int threshold = 200;

    /**
     * 降级所需的「连续低于阈值的窗口数」。
     *
     * <p>这是**防抖**用的：流量在阈值附近抖动时，只按单窗口判断会导致热/冷来回迁移。
     * 要求连续 N 个窗口都低于阈值才降级，代价是降级会晚 N 个窗口（默认 2 → 最迟晚 20 秒）。
     */
    private int demoteConsecutiveWindows = 2;

    /**
     * 冷/温 Map 的初始容量（**构造参数，不是桶数**）。
     *
     * <p>⚠️ ConcurrentHashMap 的构造参数会被换算成
     * {@code tableSizeFor((long)(1.0 + initialCapacity / 0.75))}，
     * 即实际桶数 ≈ 向上取整到 2 的幂的 (1 + 容量 × 4/3)。所以传 1024 得到的是 **2048 个桶**，
     * 不是 1024 个。反过来，若为了「要 1024 个桶」而传 512，则第 768 个商品就会触发一次扩容。
     *
     * <p>按预估最大并发商品数 ≈1000 反推：要不触发扩容需 桶数 ≥ 1000/0.75 = 1334 → 2048，
     * 对应构造参数取值区间 [769, 1536]，这里取 1024。实测确认 new CHM<>(1024) → table.length = 2048。
     */
    private int initialCapacity = 1024;

    /**
     * 热点小 Map 的初始容量。热 key 是极少数，故意开小（实测 new CHM<>(64) → 128 个桶），
     * 让它和冷 Map 在内存上真正隔离。
     */
    private int hotMapInitialCapacity = 64;

    /**
     * 冷 Map 的条目数超过该值才启动空闲清理。设得比较高是为了避免
     * 「偶发稀疏流量」的商品被反复删除又重建；正常量级下根本不会触发。
     */
    private int evictAboveSize = 8192;
}

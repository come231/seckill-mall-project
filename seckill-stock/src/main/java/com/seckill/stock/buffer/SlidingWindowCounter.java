package com.seckill.stock.buffer;

/**
 * 单个商品 key 的滑动窗口计数器。
 *
 * <p>把窗口切成若干个等宽子格（默认 10 秒窗口 / 1 秒一格 = 10 格），用环形数组按秒记账。
 * 时间前进时，把跨过的格子清零并**从总数里减去**它们的值 —— 于是 {@link #count(long)}
 * 恒等于「最近一个完整窗口内的事件数」，且记录与读取都是 O(1)，
 * 不需要每来一条消息就把所有格子加一遍，也不必存满窗口的时间戳队列。
 *
 * <p><b>为什么方法加了 synchronized：</b>RocketMQ 消费线程数是
 * {@code consumeThreadMax=4}（见 StockConsumer），同一个商品的记录可能来自多个线程。
 * 临界区只有几次数组读写，锁竞争被线程数天然限住；对「观测组件」而言，
 * 用一把短锁换掉「LongAdder + 环形数组」那套复杂且仍会有偏差的实现是划算的。
 *
 * <p><b>不在窗口内的历史：</b>只保留最近一个窗口，更早的数据直接被丢弃 —— 这是判热要的语义，
 * 不是缺陷。
 */
public final class SlidingWindowCounter {

    /** 环形格子，每格一个子窗口的事件数。 */
    private final long[] slots;

    /** 子窗口宽度（毫秒）。 */
    private final long subWindowMillis;

    /** 当前所处子窗口的编号（= 时间戳 / subWindowMillis），未初始化时为 Long.MIN_VALUE。 */
    private long lastBucket = Long.MIN_VALUE;

    /** 窗口内事件总数，增量维护，避免每次读取都遍历格子。 */
    private long windowTotal;

    SlidingWindowCounter(long windowMillis, long subWindowMillis) {
        if (subWindowMillis <= 0) {
            throw new IllegalArgumentException("subWindowMillis 必须为正数: " + subWindowMillis);
        }
        if (windowMillis <= 0) {
            throw new IllegalArgumentException("windowMillis 必须为正数: " + windowMillis);
        }
        int slotCount = (int) Math.max(1L, windowMillis / subWindowMillis);
        this.slots = new long[slotCount];
        this.subWindowMillis = subWindowMillis;
    }

    /** 记一次事件。 */
    public synchronized void record(long now) {
        advance(now);
        // floorMod 而不是 %：时间戳理论上不会为负，但不值得为此留一个下标越界的隐患
        slots[Math.floorMod(lastBucket, slots.length)]++;
        windowTotal++;
    }

    /** 读取「最近一个窗口内的事件数」。读取本身也会顺带把过期格子清掉。 */
    public synchronized long count(long now) {
        advance(now);
        return windowTotal;
    }

    /**
     * 把时间推进到 now：清零并减去所有跨过的格子。
     *
     * <p>跨过的格子数 ≥ 环形数组长度时说明整个窗口都过期了，直接整体清零，
     * 避免在长时间空闲后循环一大圈（格子数固定，其实是 O(slotCount)，但仍然更省）。
     */
    private void advance(long now) {
        long bucket = Math.floorDiv(now, subWindowMillis);
        if (lastBucket == Long.MIN_VALUE) {
            lastBucket = bucket;
            return;
        }
        long delta = bucket - lastBucket;
        if (delta <= 0) {
            // 时间没前进（同一子窗口内），或时钟回拨 —— 两种情况都什么都不做
            return;
        }
        if (delta >= slots.length) {
            java.util.Arrays.fill(slots, 0L);
            windowTotal = 0;
        } else {
            for (long b = lastBucket + 1; b <= bucket; b++) {
                int idx = Math.floorMod(b, slots.length);
                windowTotal -= slots[idx];
                slots[idx] = 0L;
            }
        }
        lastBucket = bucket;
    }
}

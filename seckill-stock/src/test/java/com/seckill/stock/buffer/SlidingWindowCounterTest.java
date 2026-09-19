package com.seckill.stock.buffer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 滑动窗口计数器的边界行为。
 *
 * <p>时间戳全部用字面量硬编码、不用 System.currentTimeMillis()，
 * 这样窗口边界在哪一格是完全确定的，不依赖运行速度、也不需要 sleep。
 */
class SlidingWindowCounterTest {

    /** 10 秒窗口 / 1 秒一格 → 10 个环形格子。 */
    private static final long T0 = 1_000_000L;

    @Test
    void countsEventsInsideWindow() {
        SlidingWindowCounter counter = new SlidingWindowCounter(10_000L, 1_000L);
        for (int i = 0; i < 5; i++) {
            counter.record(T0);
        }
        assertEquals(5L, counter.count(T0));
    }

    @Test
    void keepsEventsUntilFullWindowElapses() {
        SlidingWindowCounter counter = new SlidingWindowCounter(10_000L, 1_000L);
        for (int i = 0; i < 5; i++) {
            counter.record(T0);
        }
        // 只过了 9 秒 —— 还在窗口内
        assertEquals(5L, counter.count(T0 + 9_000L));
        // 满 10 秒 —— 整批滑出。注意是「满 10 秒」不是「超过 10 秒」
        assertEquals(0L, counter.count(T0 + 10_000L));
    }

    @Test
    void olderSubWindowSlidesOutFirst() {
        // 5 秒窗口 / 1 秒一格 → 5 个格子
        SlidingWindowCounter counter = new SlidingWindowCounter(5_000L, 1_000L);
        counter.record(T0);              // 落在第 0 格
        counter.record(T0 + 2_000L);     // 落在第 2 格
        assertEquals(2L, counter.count(T0 + 2_000L));

        // 走到第 5 秒：第 0 格正好被新格子覆盖回收，只剩第 2 格那条
        assertEquals(1L, counter.count(T0 + 5_000L));
    }

    @Test
    void longIdleClearsEverythingAtOnce() {
        SlidingWindowCounter counter = new SlidingWindowCounter(10_000L, 1_000L);
        for (int i = 0; i < 3; i++) {
            counter.record(T0);
        }
        // 空闲远超一个窗口：不应残留任何计数
        assertEquals(0L, counter.count(T0 + 60_000L));
    }

    @Test
    void clockGoingBackwardsIsIgnored() {
        SlidingWindowCounter counter = new SlidingWindowCounter(10_000L, 1_000L);
        counter.record(T0);
        counter.record(T0);
        // 时钟回拨（NTP 校正等）：不推进、不清空、不抛异常
        assertEquals(2L, counter.count(T0 - 5_000L));
    }

    @Test
    void rejectsNonPositiveParameters() {
        assertThrows(IllegalArgumentException.class, () -> new SlidingWindowCounter(10_000L, 0L));
        assertThrows(IllegalArgumentException.class, () -> new SlidingWindowCounter(0L, 1_000L));
    }
}

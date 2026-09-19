package com.seckill.stock.buffer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 热点缓冲器的核心行为：判热迁移 + 滞后降级。
 *
 * <p>全程用假时钟（{@code now} 字段 + {@code () -> now}），把 10 秒窗口压缩成
 * 「改一个数字」，所以既不需要 sleep，也不受机器快慢影响。
 */
class ProductMessageHotKeyBufferTest {

    private static final long THRESHOLD = 5L;

    private HotKeyBufferProperties props;
    private ProductMessageHotKeyBuffer buffer;

    /** 假时钟的当前时间。测试直接改它来推进时间。 */
    private long now = 1_000_000L;

    @BeforeEach
    void setUp() {
        props = new HotKeyBufferProperties();
        props.setWindowMillis(10_000L);
        props.setSubWindowMillis(1_000L);
        props.setThreshold((int) THRESHOLD);
        props.setDemoteConsecutiveWindows(2);
        buffer = new ProductMessageHotKeyBuffer(props, () -> now);
    }

    // ==================== 判热与迁移 ====================

    @Test
    void keyBelowThresholdStaysInMainMap() {
        recordTimes(2L, THRESHOLD - 1);

        assertFalse(buffer.isHot(2L));
        assertEquals(1L, buffer.mainSize());
        assertEquals(0L, buffer.hotSize());
        assertEquals(0L, buffer.promotionTotal());
    }

    @Test
    void keyReachingThresholdMigratesToHotMap() {
        recordTimes(1L, THRESHOLD);

        assertTrue(buffer.isHot(1L), "达到阈值就应迁入热点小 Map");
        assertEquals(1L, buffer.hotSize());
        assertEquals(0L, buffer.mainSize(), "迁移后应从冷 Map 中移除，不能两边都留");
        assertEquals(1L, buffer.promotionTotal());
        assertEquals(THRESHOLD, buffer.messageTotal());
    }

    @Test
    void alreadyHotKeyIsNotPromotedAgain() {
        recordTimes(1L, THRESHOLD);
        recordTimes(1L, THRESHOLD);

        assertEquals(1L, buffer.promotionTotal(), "已在热点 Map 中的 key 不应重复计一次迁移");
        assertEquals(1L, buffer.hotSize());
        assertEquals(THRESHOLD * 2, buffer.messageTotal());
    }

    @Test
    void nullProductIdIsIgnored() {
        buffer.recordMessage(null);

        assertEquals(0L, buffer.messageTotal());
        assertEquals(0L, buffer.mainSize());
    }

    @Test
    void dirtyProductIdIsSwallowedInsteadOfThrown() {
        // 消息体里的 productId 可能是 String（fastjson 按内容给类型）。脏值不能在监听器里抛异常 ——
        // 今天同样的脏值是在 processBatch 的 try/catch 里被吞掉的，提前抛会让 RocketMQ 重投，
        // 那就等于改了处理路径。
        assertDoesNotThrow(() -> buffer.recordMessage("abc"));
        assertDoesNotThrow(() -> buffer.recordMessage("  "));
        assertDoesNotThrow(() -> buffer.recordMessage(new Object()));

        assertEquals(0L, buffer.messageTotal(), "解析失败的记账不应计入总量");
        assertEquals(0L, buffer.mainSize());
    }

    @Test
    void rawProductIdOverloadAcceptsStringAndNumber() {
        // String 形式的数字是 MQ 上真实存在的形态（"1001"），必须与 Long 形态等价
        buffer.recordMessage("1001");
        buffer.recordMessage(1001);
        buffer.recordMessage(1001L);

        assertEquals(3L, buffer.messageTotal());
        assertEquals(1L, buffer.mainSize(), "三种形态应落到同一个 key 上");
        assertEquals(3L, buffer.windowCount(1001L, now));
    }

    @Test
    void disabledBufferRecordsNothing() {
        props.setEnabled(false);
        recordTimes(1L, THRESHOLD);

        assertEquals(0L, buffer.messageTotal());
        assertEquals(0L, buffer.mainSize());
    }

    // ==================== 滞后降级（本次改造的核心） ====================

    @Test
    void demotionRequiresTwoConsecutiveCoolWindows() {
        recordTimes(1L, THRESHOLD);
        assertTrue(buffer.isHot(1L));

        // 第 1 个窗口：窗口滑空，低于阈值 —— 但只冷了一个窗口，不能降级
        now += 10_000L;
        buffer.sweep(now);
        assertTrue(buffer.isHot(1L), "只连续冷了 1 个窗口就降级的话，流量在阈值附近抖动会来回迁移");
        assertEquals(0L, buffer.demotionTotal());

        // 第 2 个窗口：仍然低于阈值 —— 连续两个，这时才降级
        now += 10_000L;
        buffer.sweep(now);
        assertFalse(buffer.isHot(1L), "连续 2 个窗口低于阈值，应降级");
        assertEquals(1L, buffer.demotionTotal());
    }

    @Test
    void sweepEvaluatesAtMostOncePerWindow() {
        recordTimes(1L, THRESHOLD);
        now += 10_000L;

        // 同一个窗口内反复扫（调度器每秒跑一次，一个 10 秒窗口会跑 10 次）
        buffer.sweep(now);
        buffer.sweep(now);
        buffer.sweep(now + 500L);
        buffer.sweep(now + 999L);

        // 如果按「每次 sweep 累加一次」实现，这里会变成连续 4 个窗口、立刻降级。
        // 要求「连续两个窗口」，就必须按窗口边界判定，而不是按调度 tick。
        assertTrue(buffer.isHot(1L), "同一窗口内重复 sweep 不能累积冷窗口计数");
        assertEquals(0L, buffer.demotionTotal());
    }

    @Test
    void returningAboveThresholdResetsCoolCounter() {
        recordTimes(1L, THRESHOLD);

        // 冷了 1 个窗口
        now += 10_000L;
        buffer.sweep(now);
        assertTrue(buffer.isHot(1L));

        // 在下一个窗口内重新放量到阈值之上
        now += 5_000L;
        recordTimes(1L, THRESHOLD);

        now += 5_000L;
        buffer.sweep(now);
        assertTrue(buffer.isHot(1L), "回到阈值之上不应降级");
        assertEquals(0L, buffer.demotionTotal());

        // 计数已被清零，所以要重新连续冷两个窗口才会降级
        now += 10_000L;
        buffer.sweep(now);
        assertTrue(buffer.isHot(1L), "第一个冷窗口，不应降级");

        now += 10_000L;
        buffer.sweep(now);
        assertFalse(buffer.isHot(1L), "第二个冷窗口，应降级");
    }

    @Test
    void demotedKeyWithTrafficReturnsToMainMap() {
        recordTimes(1L, THRESHOLD);

        now += 10_000L;
        buffer.sweep(now);          // 冷 1 个窗口

        // 降级前补一点流量（低于阈值），让降级时窗口内不为零
        now += 9_000L;
        buffer.recordMessage(1L);
        now += 1_000L;
        buffer.sweep(now);          // 冷 2 个窗口 → 降级

        assertFalse(buffer.isHot(1L));
        assertEquals(1L, buffer.demotionTotal());
        // 窗口内还有流量，所以应回到冷 Map 而不是被丢弃
        assertEquals(1L, buffer.mainSize(), "窗口内仍有流量的降级 key 应回到冷 Map");
    }

    // ==================== 冷 Map 清理 ====================

    @Test
    void idleColdEntriesAreEvictedWhenMapGrowsTooLarge() {
        props.setEvictAboveSize(3);
        for (long id = 1L; id <= 5L; id++) {
            buffer.recordMessage(id);
        }
        assertEquals(5L, buffer.mainSize());

        now += 10_000L;             // 窗口滑空，全部变成「零消息」
        buffer.sweep(now);

        assertEquals(0L, buffer.mainSize(),
                "超过上限且窗口内零消息的冷条目应被清理，否则历史上出现过的每个商品都会永久占位");
    }

    @Test
    void evictionIsSkippedWhileUnderTheLimit() {
        props.setEvictAboveSize(8192);
        recordTimes(9L, THRESHOLD - 1);

        now += 10_000L;
        buffer.sweep(now);

        assertEquals(1L, buffer.mainSize(),
                "没到上限就不该清理，避免稀疏流量的商品被反复删除又重建");
    }

    // ==================== 窗口读取 ====================

    @Test
    void windowCountSlidesOutAfterFullWindow() {
        recordTimes(7L, 3L);
        assertEquals(3L, buffer.windowCount(7L, now));
        assertEquals(0L, buffer.windowCount(7L, now + 10_000L));
    }

    @Test
    void unknownProductHasZeroCount() {
        assertEquals(0L, buffer.windowCount(999L, now));
        assertFalse(buffer.isHot(999L));
        assertTrue(buffer.hotProductIds().isEmpty());
    }

    private void recordTimes(long productId, long times) {
        for (long i = 0L; i < times; i++) {
            buffer.recordMessage(productId);
        }
    }
}

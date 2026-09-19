package com.seckill.stock.buffer;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 指标注册与取值。
 *
 * <p>用 SimpleMeterRegistry 而不是起 Spring 上下文：本机没有 Nacos/RocketMQ，
 * {@code @SpringBootTest} 根本加载不起来（既有的 contextLoads 就是这么红的）。
 */
class HotKeyBufferMetricsTest {

    private static final long NOW = 1_000_000L;

    private ProductMessageHotKeyBuffer buffer;
    private HotKeyBufferMetrics metrics;
    private SimpleMeterRegistry registry;

    @BeforeEach
    void setUp() {
        HotKeyBufferProperties props = new HotKeyBufferProperties();
        props.setWindowMillis(10_000L);
        props.setSubWindowMillis(1_000L);
        props.setThreshold(5);
        buffer = new ProductMessageHotKeyBuffer(props, () -> NOW);

        metrics = new HotKeyBufferMetrics(buffer);
        registry = new SimpleMeterRegistry();
        metrics.bindTo(registry);
    }

    @Test
    void allMetersAreRegistered() {
        assertNotNull(registry.find(HotKeyBufferMetrics.BUCKET_COUNT).gauge(), "桶数量 Gauge 未注册");
        assertNotNull(registry.find(HotKeyBufferMetrics.NONEMPTY_BIN_COUNT).gauge(), "非空桶数 Gauge 未注册");
        assertNotNull(registry.find(HotKeyBufferMetrics.TREEBIN_BIN_COUNT).gauge(), "红黑树桶数 Gauge 未注册");
        assertNotNull(registry.find(HotKeyBufferMetrics.TREEIFY_TOTAL).counter(), "树化累计 Counter 未注册");
        assertNotNull(registry.find("hot.buffer.main.size").gauge(), "冷 Map 大小 Gauge 未注册");
        assertNotNull(registry.find("hot.buffer.hot.size").gauge(), "热点 Map 大小 Gauge 未注册");
        assertNotNull(registry.find("hot.buffer.message.total").functionCounter(), "消息总数未注册");
        assertNotNull(registry.find("hot.buffer.promotion.total").functionCounter(), "迁移次数未注册");
        assertNotNull(registry.find("hot.buffer.demotion.total").functionCounter(), "降级次数未注册");
    }

    @Test
    void samplingPublishesRealBucketCount() {
        buffer.recordMessage(1L);
        metrics.sampleInternals();

        double buckets = registry.get(HotKeyBufferMetrics.BUCKET_COUNT).gauge().value();
        assertEquals(2048d, buckets,
                "默认 initialCapacity=1024 对应 2048 个桶；这里同时验证了反射真的读到了 table.length");

        double nonEmpty = registry.get(HotKeyBufferMetrics.NONEMPTY_BIN_COUNT).gauge().value();
        assertEquals(1d, nonEmpty, "只放了一个 key，非空桶应为 1");

        double treeBins = registry.get(HotKeyBufferMetrics.TREEBIN_BIN_COUNT).gauge().value();
        assertEquals(0d, treeBins, "Long key 哈希分布均匀，单个 key 不可能触发树化");
    }

    @Test
    void businessCountersMirrorTheBuffer() {
        for (int i = 0; i < 5; i++) {
            buffer.recordMessage(1L);
        }
        double messages = registry.get("hot.buffer.message.total").functionCounter().count();
        assertEquals(5d, messages);

        double promotions = registry.get("hot.buffer.promotion.total").functionCounter().count();
        assertEquals(1d, promotions, "达到阈值应发生一次迁移");

        double hotSize = registry.get("hot.buffer.hot.size").gauge().value();
        assertEquals(1d, hotSize);
    }

    @Test
    void treeifyCounterAccumulatesOnRisesAndIgnoresDegradation() {
        metrics.applyTreeBinSample(0);
        metrics.applyTreeBinSample(2);
        assertEquals(2d, registry.get(HotKeyBufferMetrics.TREEIFY_TOTAL).counter().count());

        metrics.applyTreeBinSample(2);
        assertEquals(2d, registry.get(HotKeyBufferMetrics.TREEIFY_TOTAL).counter().count(),
                "红黑树桶数没变，不应累加");

        // 桶退化回链表是观测不到的（JDK 没暴露），累计值保持不变 —— 这正是「近似值」的含义
        metrics.applyTreeBinSample(1);
        assertEquals(2d, registry.get(HotKeyBufferMetrics.TREEIFY_TOTAL).counter().count(),
                "桶数回落不应让累计值变小");

        metrics.applyTreeBinSample(4);
        assertEquals(5d, registry.get(HotKeyBufferMetrics.TREEIFY_TOTAL).counter().count(),
                "从 1 涨到 4 应补记 3 次");
    }

    @Test
    void recoveringFromUnavailableDoesNotSpike() {
        // -1 是「反射不可用」的哨兵值。从 -1 恢复到正常值时，
        // 如果不做判断就会把整个值当成一次暴涨记进去。
        metrics.applyTreeBinSample(-1);
        metrics.applyTreeBinSample(3);

        assertEquals(0d, registry.get(HotKeyBufferMetrics.TREEIFY_TOTAL).counter().count(),
                "从 -1 恢复不应被当成树化");
    }

    @Test
    void metricsDoNotCarryProductIdAsTag() {
        buffer.recordMessage(1L);
        buffer.recordMessage(2L);
        metrics.sampleInternals();

        // productId 是无界基数：一旦成为标签，每个商品都会生成一条独立时间序列，
        // Prometheus 的内存会被打爆。这里把「不得出现商品维度标签」钉成断言，
        // 防止以后有人为了「看单个商品的量」顺手加一个 tag。
        registry.getMeters().forEach(meter -> meter.getId().getTags().forEach(tag ->
                assertFalse(tag.getKey().toLowerCase().contains("product"),
                        "指标 " + meter.getId().getName() + " 上出现了商品维度标签 " + tag.getKey()
                                + " —— 无界基数，会打爆 Prometheus")));
    }
}

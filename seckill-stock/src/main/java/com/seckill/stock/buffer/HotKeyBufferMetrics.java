package com.seckill.stock.buffer;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 把 {@link ProductMessageHotKeyBuffer} 的内部状态暴露成 Micrometer 指标，
 * 经 {@code /actuator/prometheus} 被 Prometheus 抓走。
 *
 * <p>实现 {@link MeterBinder}：Spring Boot 会自动发现并绑定容器里的所有 MeterBinder Bean，
 * 不需要在任何地方手工调用 {@code bindTo}。
 *
 * <p><b>⚠️ 绝不拿 productId 当标签。</b>商品 ID 是无界基数，一旦打成标签，
 * 每个商品都会生成一条独立的时间序列，Prometheus 内存会被打爆。
 * 商品维度的明细只留在内存的 Map key 里，指标只输出聚合值。
 *
 * <p><b>采样与抓取解耦：</b>反射扫 table 是 O(桶数) 的，不能让 Prometheus 每次抓取
 * （默认 15 秒一次）都触发；所以由本类每秒采样一次写进 AtomicLong，Gauge 只读缓存值。
 * 附带好处是抓到的数值在同一采样周期内自洽。
 */
@Slf4j
@Component
public class HotKeyBufferMetrics implements MeterBinder {

    /** 冷 Map 的真实桶数（table.length）。-1 表示反射不可用。 */
    public static final String BUCKET_COUNT = "hot.buffer.bucket.count";

    /** 非空桶数，可用来观察哈希分布质量。 */
    public static final String NONEMPTY_BIN_COUNT = "hot.buffer.nonempty.bin.count";

    /** 当前处于红黑树形态的桶数。 */
    public static final String TREEBIN_BIN_COUNT = "hot.buffer.treebin.bin.count";

    /** 累计树化次数。⚠️ 近似值，见下方说明。 */
    public static final String TREEIFY_TOTAL = "hot.buffer.treeify.total";

    private static final long SAMPLE_INTERVAL_MS = 1000L;

    private final ProductMessageHotKeyBuffer buffer;

    private final AtomicLong bucketCount = new AtomicLong(-1);
    private final AtomicLong nonEmptyBinCount = new AtomicLong(-1);
    private final AtomicLong treeBinBinCount = new AtomicLong(-1);
    private final AtomicLong treeifyTotal = new AtomicLong(0);

    /**
     * 树化计数的 Counter。bindTo 时创建；采样时增量累加。
     * 存成字段而不是每次 {@code registry.counter(name)} 查一遍，省掉每秒一次的查找。
     */
    private volatile Counter treeifyCounter;

    public HotKeyBufferMetrics(ProductMessageHotKeyBuffer buffer) {
        this.buffer = buffer;
    }

    /**
     * 每秒采样一次 ConcurrentHashMap 的内部结构。
     *
     * <p><b>为什么「累计树化次数」是近似值：</b>JDK 的 ConcurrentHashMap 没有树化计数器，
     * 只有「当前有多少个桶是红黑树形态」这个可观测量。这里用它的<b>上升沿</b>推导累计次数：
     * 桶数从 2 涨到 3 就认为期间发生了 1 次树化。
     *
     * <p>失真之处：漏掉「树化 → 退化回链表 → 再树化」的循环 —— 桶数若在同一秒内
     * 先涨后落，会被完全看不见。真实的精确计数只能改写 ConcurrentHashMap 才能拿到
     * （treeifyBin 是私有方法，无 JMX/MBean 暴露），那个代价不值得。
     */
    @Scheduled(fixedDelay = SAMPLE_INTERVAL_MS)
    public void sampleInternals() {
        ChmIntrospector.ChmStats stats = buffer.mainMapStats();
        bucketCount.set(stats.bucketCount);
        nonEmptyBinCount.set(stats.nonEmptyBins);
        applyTreeBinSample(stats.treeBinBins);
    }

    /**
     * 把「当前红黑树桶数」这个采样值折算进累计计数。
     *
     * <p>单独抽出来是因为：用 {@code Long} 当 key 时，哈希分布很均匀，
     * 实践中几乎撞不出 8 个 key 同桶，所以没法通过真实数据触发这段逻辑。
     * 抽成一个可直接传入采样值的方法，测试才能真正覆盖到它。
     *
     * @param currentTreeBins 本次采样到的红黑树桶数；-1 表示反射不可用
     */
    void applyTreeBinSample(long currentTreeBins) {
        long previousTreeBins = treeBinBinCount.getAndSet(currentTreeBins);

        // 两边都 >= 0 才算有效变化：-1 是「反射不可用」的哨兵值，
        // 不加这个判断的话，反射恢复可用的那一瞬间会被当成一次暴涨。
        if (currentTreeBins >= 0 && previousTreeBins >= 0 && currentTreeBins > previousTreeBins) {
            long delta = currentTreeBins - previousTreeBins;
            treeifyTotal.addAndGet(delta);
            Counter counter = treeifyCounter;
            if (counter != null) {
                counter.increment(delta);
            }
        }
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        this.treeifyCounter = Counter.builder(TREEIFY_TOTAL)
                .description("累计链表转红黑树的次数（由红黑树桶数的上升沿推导，近似值）")
                .register(registry);

        Gauge.builder(BUCKET_COUNT, bucketCount, AtomicLong::doubleValue)
                .description("冷 Map 的真实桶数 ConcurrentHashMap.table.length（-1 表示需要 --add-opens）")
                .register(registry);
        Gauge.builder(NONEMPTY_BIN_COUNT, nonEmptyBinCount, AtomicLong::doubleValue)
                .description("冷 Map 的非空桶数，可观察哈希分布质量")
                .register(registry);
        Gauge.builder(TREEBIN_BIN_COUNT, treeBinBinCount, AtomicLong::doubleValue)
                .description("冷 Map 当前处于红黑树形态的桶数")
                .register(registry);

        Gauge.builder("hot.buffer.main.size", buffer, b -> (double) b.mainSize())
                .description("冷/温商品条目数")
                .register(registry);
        Gauge.builder("hot.buffer.hot.size", buffer, b -> (double) b.hotSize())
                .description("热点商品条目数")
                .register(registry);

        FunctionCounter.builder("hot.buffer.message.total", buffer, b -> (double) b.messageTotal())
                .description("累计计入缓冲器的商品消息数")
                .register(registry);
        FunctionCounter.builder("hot.buffer.promotion.total", buffer, b -> (double) b.promotionTotal())
                .description("冷 Map → 热点小 Map 的迁移次数")
                .register(registry);
        FunctionCounter.builder("hot.buffer.demotion.total", buffer, b -> (double) b.demotionTotal())
                .description("热点小 Map → 冷 Map 的迁回次数（须连续多个窗口低于阈值）")
                .register(registry);

        if (!ChmIntrospector.available()) {
            log.warn("ConcurrentHashMap 反射不可用，{} / {} / {} 将恒为 -1",
                    BUCKET_COUNT, NONEMPTY_BIN_COUNT, TREEBIN_BIN_COUNT);
        }
    }
}

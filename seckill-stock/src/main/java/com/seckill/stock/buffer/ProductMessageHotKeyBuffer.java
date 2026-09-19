package com.seckill.stock.buffer;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.LongSupplier;

/**
 * 商品消息热点缓冲器：按 productId 统计消息量，用 10 秒滑动窗口自动识别热点商品，
 * 并把热点 key 迁移到独立的小 Map。
 *
 * <p><b>定位是「纯观测层」——不改变消息处理路径。</b>它只记账：库存扣减的聚合、事务边界、
 * 幂等、落库时机全都不受影响。调用方在消息刚解析出 productId 的地方记一笔即可
 * （见 {@code StockConsumer} 的监听器）。
 *
 * <p><b>两级 Map：</b>
 * <ul>
 *   <li>{@code mainMap} —— 冷/温商品，按预估最大并发商品数预设初始容量</li>
 *   <li>{@code hotMap} —— 极少数热点商品，独立小 Map，与冷数据在内存上真正隔离</li>
 * </ul>
 *
 * <p><b>升级：</b>窗口内消息数 ≥ 阈值 → 迁入 hotMap。<br>
 * <b>降级：</b>必须<b>连续多个窗口</b>低于阈值才迁回（默认 2 个），这是防抖 ——
 * 只按单个窗口判断的话，流量在阈值附近抖动会让同一个商品在两个 Map 之间来回迁移。
 *
 * <p><b>并发下的已知中间态（良性，不修）：</b>迁移的瞬间，两个 Map 可能同时持有
 * <b>同一个</b> {@link SlidingWindowCounter} 对象引用。此时并发的记账写的是同一个对象，
 * <b>计数不会丢也不会重</b>，只是该商品的「归属」短暂不一致。对观测组件而言这个代价
 * 远小于引入一把全局锁，所以选择不修，而不是没意识到。
 */
@Slf4j
@Component
public class ProductMessageHotKeyBuffer {

    /**
     * 判定扫描的间隔。故意不做成可配项：{@link #sweep(long)} 是按<b>窗口边界</b>判定的
     * （每个窗口只算一次），这个间隔只决定「窗口结束后最晚多久被判定到」，改它不影响语义。
     */
    private static final long SWEEP_INTERVAL_MS = 1000L;

    private final HotKeyBufferProperties props;

    /** 时钟。抽成可注入是为了让单元测试不用 sleep 就能精确驱动窗口边界。 */
    private final LongSupplier clock;

    /** 冷/温商品。 */
    private final ConcurrentHashMap<Long, SlidingWindowCounter> mainMap;

    /** 热点商品。键相同，但值多带降级判定所需的滞后状态。 */
    private final ConcurrentHashMap<Long, HotEntry> hotMap;

    private final LongAdder messageTotal = new LongAdder();
    private final LongAdder promotionTotal = new LongAdder();
    private final LongAdder demotionTotal = new LongAdder();

    @Autowired
    public ProductMessageHotKeyBuffer(HotKeyBufferProperties props) {
        this(props, System::currentTimeMillis);
    }

    /** 供单元测试注入假时钟用（与本类同包）。 */
    ProductMessageHotKeyBuffer(HotKeyBufferProperties props, LongSupplier clock) {
        this.props = props;
        this.clock = clock;
        // ⚠️ 构造参数是「预估元素数」不是「桶数」：new CHM<>(1024) 的 table.length 是 2048。
        //    详见 HotKeyBufferProperties#initialCapacity 的说明。
        this.mainMap = new ConcurrentHashMap<>(props.getInitialCapacity());
        this.hotMap = new ConcurrentHashMap<>(props.getHotMapInitialCapacity());
    }

    /**
     * 记一条商品消息。这是本组件唯一的写入入口，由消息监听器在解析出 productId 后调用。
     *
     * @param productId 商品 ID，为 null 时忽略（消息体缺字段的兜底）
     */
    public void recordMessage(Long productId) {
        if (productId == null || !props.isEnabled()) {
            return;
        }
        long now = clock.getAsLong();
        messageTotal.increment();

        // 先查热点小 Map：热点商品的消息不应该再去碰冷 Map 的桶
        HotEntry hot = hotMap.get(productId);
        if (hot != null) {
            hot.counter.record(now);
            return;
        }

        SlidingWindowCounter counter = mainMap.computeIfAbsent(productId, k -> newCounter());
        counter.record(now);

        if (counter.count(now) >= threshold()) {
            promote(productId, counter);
        }
    }

    /**
     * 记账的重载：直接吃消息体里刚取出来的原始值（fastjson 给的多半是 Integer/Long，也可能是 String）。
     *
     * <p><b>为什么要有这个重载：</b>监听器里若直接调 {@code toLong(...)} 再记账，一个脏的 productId
     * （比如 "abc"）就会在<b>监听器里</b>抛 NumberFormatException。而今天这条路线上，同样的脏值是在
     * {@code processBatch} 的 try/catch 里被吞掉、转投延时队列的。把异常提前到监听器里抛，
     * 会让 RocketMQ 判定消费失败并重投 —— 那就等于<b>改了处理路径</b>，违背本组件的定位。
     *
     * <p>所以解析失败只记一行 debug 然后忽略，<b>绝不抛异常</b>：观测层不能因为一个脏字段
     * 把整条消息的处理搞崩。
     */
    public void recordMessage(Object rawProductId) {
        Long id = parseProductId(rawProductId);
        if (id != null) {
            recordMessage(id);
        }
    }

    private static Long parseProductId(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number) {
            return ((Number) raw).longValue();
        }
        try {
            return Long.valueOf(raw.toString().trim());
        } catch (NumberFormatException e) {
            log.debug("商品 ID 不是数字，已跳过本次观测记账 raw={}", raw);
            return null;
        }
    }

    /** 由调度器每秒驱动一次。见 {@link #SWEEP_INTERVAL_MS} 的说明。 */
    @Scheduled(fixedDelay = SWEEP_INTERVAL_MS)
    public void scheduledSweep() {
        sweep(clock.getAsLong());
    }

    /**
     * 推进窗口边界：判定热点降级 + 清理冷 Map 的空闲条目。
     *
     * <p>public 是刻意的 —— 调度器只是它的调用者，单元测试可以直接传假时间调用它，
     * 不必等真实的 10 秒窗口。
     *
     * <p>期望由<b>单个</b>线程调用（{@code @Scheduled} 默认就是单线程调度）。
     * {@link HotEntry#consecutiveCoolWindows} 等滞后状态没有做并发保护，依赖这一点。
     */
    public void sweep(long now) {
        if (!props.isEnabled()) {
            return;
        }
        demoteCoolHotKeys(now);
        evictIdleColdKeys(now);
    }

    /**
     * 热点降级判定（需求「连续两个窗口低于阈值才降级」）。
     *
     * <p>关键点：判定必须<b>按窗口边界</b>进行，而不是每次 sweep 都判一次。
     * sweep 每秒跑一次，若每次都累加，那「连续两个窗口」会被误实现成「连续两秒」，
     * 滞后量从 20 秒缩成 2 秒，防抖就名存实亡了。
     */
    private void demoteCoolHotKeys(long now) {
        long currentWindow = Math.floorDiv(now, props.getWindowMillis());

        for (Map.Entry<Long, HotEntry> entry : hotMap.entrySet()) {
            HotEntry hot = entry.getValue();
            if (hot.lastEvaluatedWindow == currentWindow) {
                continue;   // 本窗口已经判过了
            }
            hot.lastEvaluatedWindow = currentWindow;

            if (hot.counter.count(now) >= threshold()) {
                // 回到阈值之上 → 连续冷窗口数清零，重新计数
                hot.consecutiveCoolWindows = 0;
            } else if (++hot.consecutiveCoolWindows >= props.getDemoteConsecutiveWindows()) {
                demote(entry.getKey(), hot, now);
            }
        }
    }

    /**
     * 冷 Map 的空闲清理。
     *
     * <p>ConcurrentHashMap 只增不缩（扩容后即使元素删光，table 也不会变小），所以必须显式清理，
     * 否则「历史上出现过的每个商品」都会永久占一个条目。
     *
     * <p>只在条目数超过 {@code evictAboveSize} 时才动手：常态下不触发，避免
     * 「偶发稀疏流量」的商品被反复删除又重建。
     */
    private void evictIdleColdKeys(long now) {
        if (mainMap.size() <= props.getEvictAboveSize()) {
            return;
        }
        int before = mainMap.size();
        // 窗口内零消息 = 已经是冷的，删掉；下次再来消息会重新创建
        mainMap.entrySet().removeIf(entry -> entry.getValue().count(now) == 0);
        log.info("冷 Map 条目数 {} 超过上限 {}，已清理 {} 个窗口内零消息的商品（剩余 {}）",
                before, props.getEvictAboveSize(), before - mainMap.size(), mainMap.size());
    }

    /**
     * 升入热点小 Map。
     *
     * <p>顺序很重要：<b>先 put 进 hotMap，再 remove 出 mainMap</b>。
     * 反过来会有一个瞬间两个 Map 都查不到该商品，期间到达的消息会新建一个空计数器，
     * 把那段时间的计数丢掉。按这个顺序则最多是「两边都能查到同一个对象」，是无害的。
     *
     * <p>remove 用两参版本 {@code remove(key, value)}：只有当 mainMap 里放的还是
     * 我们手上这个计数器时才删。否则可能误删掉别的线程刚放进去的新对象。
     */
    private void promote(Long productId, SlidingWindowCounter counter) {
        HotEntry entry = new HotEntry(counter);
        if (hotMap.putIfAbsent(productId, entry) == null) {
            mainMap.remove(productId, counter);
            promotionTotal.increment();
            log.debug("商品 {} 触发热点阈值，已迁入热点小 Map", productId);
        }
    }

    /**
     * 降回冷 Map。
     *
     * <p>顺序与升级相反：<b>先 put 回 mainMap，再 remove 出 hotMap</b>，同样是为了不留空窗。
     * 窗口内已经零消息的直接丢弃（不留占位）——它已经是彻头彻尾的冷数据，
     * 下次来消息会重建，没必要占着内存。
     */
    private void demote(Long productId, HotEntry hot, long now) {
        if (!hotMap.remove(productId, hot)) {
            return;     // 已经被别人处理过了
        }
        demotionTotal.increment();
        if (hot.counter.count(now) > 0) {
            mainMap.put(productId, hot.counter);
        }
        log.debug("商品 {} 连续 {} 个窗口低于阈值，已退出热点小 Map",
                productId, props.getDemoteConsecutiveWindows());
    }

    private SlidingWindowCounter newCounter() {
        return new SlidingWindowCounter(props.getWindowMillis(), props.getSubWindowMillis());
    }

    /** 阈值至少为 1：配成 0 或负数会导致所有商品一进来就被判成热，等于没有阈值。 */
    private int threshold() {
        return Math.max(1, props.getThreshold());
    }

    // ==================== 供监控与排查读取 ====================

    /** 冷 Map 内部结构快照（桶数量、非空桶数、红黑树桶数）。 */
    public ChmIntrospector.ChmStats mainMapStats() {
        return ChmIntrospector.snapshot(mainMap);
    }

    public long mainSize() {
        return mainMap.size();
    }

    public long hotSize() {
        return hotMap.size();
    }

    public long messageTotal() {
        return messageTotal.sum();
    }

    public long promotionTotal() {
        return promotionTotal.sum();
    }

    public long demotionTotal() {
        return demotionTotal.sum();
    }

    /** 该商品当前是否在热点小 Map 中。 */
    public boolean isHot(Long productId) {
        return hotMap.containsKey(productId);
    }

    /** 该商品当前窗口内的消息数（冷热两个 Map 都会查）。 */
    public long windowCount(Long productId, long now) {
        HotEntry hot = hotMap.get(productId);
        if (hot != null) {
            return hot.counter.count(now);
        }
        SlidingWindowCounter counter = mainMap.get(productId);
        return counter == null ? 0L : counter.count(now);
    }

    /** 当前所有热点商品的 ID（只读视图，供排查用）。 */
    public Set<Long> hotProductIds() {
        return java.util.Collections.unmodifiableSet(hotMap.keySet());
    }

    /**
     * 热点条目的滞后状态。降级判定要「连续 N 个窗口低于阈值」，
     * 所以除了计数器还得记住已经连续冷了几个窗口。
     */
    private static final class HotEntry {

        final SlidingWindowCounter counter;

        /** 已经连续多少个窗口低于阈值。回到阈值之上立即清零。 */
        int consecutiveCoolWindows;

        /**
         * 上次做降级判定时所在的窗口编号。
         * 用它保证「一个窗口只判定一次」——见 {@link #demoteCoolHotKeys(long)} 的说明。
         */
        long lastEvaluatedWindow = Long.MIN_VALUE;

        HotEntry(SlidingWindowCounter counter) {
            this.counter = counter;
        }
    }
}

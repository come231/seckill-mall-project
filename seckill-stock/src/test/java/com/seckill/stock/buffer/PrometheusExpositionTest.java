package com.seckill.stock.buffer;

import io.micrometer.prometheus.PrometheusConfig;
import io.micrometer.prometheus.PrometheusMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 钉住指标在 {@code /actuator/prometheus} 上暴露的<b>字面名字</b>。
 *
 * <p>为什么要专门测这个：Grafana 看板 JSON 里的 PromQL 是按这些名字写死的，
 * 而 Micrometer 的命名会被 Prometheus 的命名约定改写（点变下划线、Counter 可能补 {@code _total}），
 * 改一个 Meter 名字不会有任何编译错误，只会让看板默默变空。把它钉成断言，
 * 改名字的人会在这里被拦下来。
 *
 * <p>这些名字是<b>实测</b>出来的，不是照约定推的：起初以为 Counter 会被写成
 * {@code hot_buffer_message_total_total}（Micrometer 补 {@code _total}），
 * 实际抓一次发现名字里已经带 {@code _total} 时不会再补，所以就是 {@code hot_buffer_message_total}。
 */
class PrometheusExpositionTest {

    private ProductMessageHotKeyBuffer buffer;
    private HotKeyBufferMetrics metrics;
    private PrometheusMeterRegistry registry;

    @BeforeEach
    void setUp() {
        HotKeyBufferProperties props = new HotKeyBufferProperties();
        buffer = new ProductMessageHotKeyBuffer(props, () -> 1_000_000L);
        metrics = new HotKeyBufferMetrics(buffer);
        registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        metrics.bindTo(registry);
        buffer.recordMessage(1L);
        metrics.sampleInternals();
    }

    @Test
    void exposedNamesMatchWhatTheDashboardQueries() {
        Set<String> names = registry.scrape().lines()
                .filter(line -> line.startsWith("hot_buffer_"))
                .map(line -> line.split("\\{")[0].split(" ")[0])
                .collect(Collectors.toSet());

        for (String expected : new String[]{
                "hot_buffer_bucket_count",
                "hot_buffer_nonempty_bin_count",
                "hot_buffer_treebin_bin_count",
                "hot_buffer_treeify_total",
                "hot_buffer_main_size",
                "hot_buffer_hot_size",
                "hot_buffer_message_total",
                "hot_buffer_promotion_total",
                "hot_buffer_demotion_total"}) {
            assertTrue(names.contains(expected),
                    "看板按 " + expected + " 查询，但实际暴露的是 " + names + " —— 改了 Meter 名字就要同步改看板 JSON");
        }
    }

    @Test
    void bucketCountIsActuallyExposedNotJustInternallyCorrect() {
        // 这条把「反射能用」一路验到 Prometheus 文本输出上：前一个测试只保证名字在，
        // 这里保证值是真实桶数而不是 -1（漏配 --add-opens 时就是 -1）。
        assertTrue(registry.scrape().contains("hot_buffer_bucket_count 2048.0"),
                "暴露出来的桶数不是 2048，实际抓到的内容是：\n" + registry.scrape());
    }
}

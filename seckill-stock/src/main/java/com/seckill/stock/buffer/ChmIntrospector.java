package com.seckill.stock.buffer;

import lombok.extern.slf4j.Slf4j;

import java.lang.reflect.Field;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 读取 {@link ConcurrentHashMap} 内部结构的探针：桶数量、非空桶数、红黑树桶数。
 *
 * <p><b>为什么必须用反射：</b>JDK 的 ConcurrentHashMap 没有暴露任何容量/冲突信息。
 * {@code size()} 是元素个数而非桶数，两者不能混。{@code table} 是 private 字段，
 * 只能反射读。
 *
 * <p><b>⚠️ JDK 16+ 必须加 --add-opens（本机 JDK 21 实测）：</b>
 * <pre>
 * --add-opens java.base/java.util.concurrent=ALL-UNNAMED
 * </pre>
 * 不加的话 {@code setAccessible} 会抛
 * {@code InaccessibleObjectException: module java.base does not "opens java.util.concurrent"}。
 * 本类对此的做法是<b>降级而不是崩</b>：所有取值返回 -1、只 WARN 一次、应用照常启动。
 * 所以「桶相关指标恒为 -1」= 忘了加这个启动参数，不是代码问题。
 *
 * <p><b>为什么构造参数不等于桶数：</b>{@code new ConcurrentHashMap<>(1024)} 的
 * {@code table.length} 是 <b>2048</b>。构造参数会被换算成
 * {@code tableSizeFor((long)(1.0 + initialCapacity / 0.75))}。别把两者当一回事。
 *
 * <p><b>关于「链表转红黑树次数」：</b>JDK <b>没有</b>这个计数器，{@code treeifyBin}
 * 是私有方法，也没有 JMX/MBean 暴露。本类只能给出「当前处于红黑树形态的桶数」这个
 * <b>真实值</b>（{@link ChmStats#treeBinBins}）。累计的「树化次数」是由它的上升沿
 * 推导出来的<b>近似值</b>（见 {@code HotKeyBufferMetrics}），会漏掉
 * 「树化 → 退化 → 再树化」这种来回循环。这是已知失真，不是 bug。
 */
@Slf4j
public final class ChmIntrospector {

    /** 缺少该启动参数时反射会被 JDK 拒绝，日志里直接把这行打印出来，省得去查。 */
    private static final String FIX_HINT = "--add-opens java.base/java.util.concurrent=ALL-UNNAMED";

    /** CHM 红黑树桶的实现类名。见 {@link #snapshot} 里的说明：不能写 instanceof。 */
    private static final String TREE_BIN_CLASS_NAME = "TreeBin";

    /** ConcurrentHashMap.table，解析失败为 null（表示当前 JVM 不允许反射）。 */
    private static final Field TABLE_FIELD = resolveTableField();

    /** 只提示一次，避免每次采样（默认每秒一次）刷屏。 */
    private static volatile boolean warned = false;

    private ChmIntrospector() {
    }

    /** 当前 JVM 是否允许反射读 ConcurrentHashMap 内部结构。 */
    public static boolean available() {
        return TABLE_FIELD != null;
    }

    /**
     * 采样一次内部结构。**不抛异常**：不允许反射或表未初始化时，用 -1 / 0 表达。
     *
     * @param map 目标 Map，为 null 时按「不可用」处理
     */
    public static ChmStats snapshot(ConcurrentHashMap<?, ?> map) {
        if (map == null) {
            // 这里**不能**走 warnOnce()：入参为 null 说明调用方传错了，与「JDK 不让反射」毫无关系。
            // 早期版本把两种原因混在一起，结果纯属入参错误的场景也会打印
            // 「请加 --add-opens」——照着做的人会白折腾一轮。诊断信息指错方向比没有更糟。
            return ChmStats.unavailable();
        }
        if (TABLE_FIELD == null) {
            warnOnce();
            return ChmStats.unavailable();
        }
        try {
            Object[] table = (Object[]) TABLE_FIELD.get(map);
            // 空 Map 的 table 是 null —— ConcurrentHashMap 懒初始化，第一次 put 才建表。
            // 这是实测踩到的：不加这个判断，首次采样直接 NullPointerException。
            if (table == null) {
                return new ChmStats(0, 0, 0);
            }
            int nonEmpty = 0;
            int treeBins = 0;
            for (Object bin : table) {
                if (bin == null) {
                    continue;
                }
                nonEmpty++;
                // TreeBin 是 CHM 的静态内部类，桶里元素超过 8 个且表长 ≥ 64 时才会出现。
                // ⚠️ 不能写 `instanceof ConcurrentHashMap.TreeBin` —— 这个类是**包级私有**的，
                //    跨包引用直接编译不过。只能按类名判断。
                if (TREE_BIN_CLASS_NAME.equals(bin.getClass().getSimpleName())) {
                    treeBins++;
                }
            }
            return new ChmStats(table.length, nonEmpty, treeBins);
        } catch (Throwable t) {
            // 反射失败一律降级：观测组件绝不能把主流程带崩
            warnOnce();
            return ChmStats.unavailable();
        }
    }

    private static Field resolveTableField() {
        try {
            Field f = ConcurrentHashMap.class.getDeclaredField("table");
            f.setAccessible(true);
            return f;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void warnOnce() {
        if (warned) {
            return;
        }
        warned = true;
        log.warn("无法反射读取 ConcurrentHashMap 内部结构，桶数量/红黑树相关指标将恒为 -1。"
                + "原因是 JDK 16+ 的强封装。启动参数加上：{}", FIX_HINT);
    }

    /** 一次采样的结果。字段为 -1 表示「取不到」，0 表示「表还没建」。 */
    public static final class ChmStats {

        /** table.length，即真实桶数。 */
        public final int bucketCount;

        /** 非空桶数，可用来观察哈希分布质量。 */
        public final int nonEmptyBins;

        /** 当前处于红黑树（TreeBin）形态的桶数。 */
        public final int treeBinBins;

        ChmStats(int bucketCount, int nonEmptyBins, int treeBinBins) {
            this.bucketCount = bucketCount;
            this.nonEmptyBins = nonEmptyBins;
            this.treeBinBins = treeBinBins;
        }

        static ChmStats unavailable() {
            return new ChmStats(-1, -1, -1);
        }
    }
}

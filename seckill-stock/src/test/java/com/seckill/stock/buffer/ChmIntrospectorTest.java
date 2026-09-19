package com.seckill.stock.buffer;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ConcurrentHashMap 反射探针。
 *
 * <p>这个测试类同时承担一个「配置哨兵」的职责：它证明 surefire 的
 * {@code --add-opens java.base/java.util.concurrent=ALL-UNNAMED} 配对了。
 * 把 pom 里那行 argLine 删掉，这个类会红 —— 这正是想要的效果，
 * 因为漏配时生产代码只会静默返回 -1，不报任何错。
 */
class ChmIntrospectorTest {

    @Test
    void reflectionWorksSoAddOpensIsConfigured() {
        // 故意不写成 assumeTrue 跳过：这个断言的目的是「确保启动参数没被漏掉」，
        // 漏了它必须失败，而不是被安静地跳过。
        assertTrue(ChmIntrospector.available(),
                "反射不可用 —— 说明 surefire 的 argLine 里那个 add-opens 参数被删了，"
                        + "或者应用启动时没加 --add-opens java.base/java.util.concurrent=ALL-UNNAMED");
    }

    @Test
    void emptyMapReportsZeroBucketsInsteadOfThrowing() {
        // ConcurrentHashMap 懒初始化：没 put 过的话 table 字段是 null。
        // 不加判断的话，第一次采样就会 NullPointerException（这个坑实测踩过）。
        ConcurrentHashMap<Long, Long> map = new ConcurrentHashMap<>(1024);
        ChmIntrospector.ChmStats stats = ChmIntrospector.snapshot(map);
        assertEquals(0, stats.bucketCount);
        assertEquals(0, stats.nonEmptyBins);
        assertEquals(0, stats.treeBinBins);
    }

    @Test
    void constructorArgumentIsNotTheBucketCount() {
        ConcurrentHashMap<Long, Long> map = new ConcurrentHashMap<>(1024);
        map.put(1L, 1L);
        ChmIntrospector.ChmStats stats = ChmIntrospector.snapshot(map);

        // 实测：构造参数 1024 → table.length 是 2048（内部按 1 + 1024/0.75 换算再向上取 2 的幂）。
        // 把这行钉成断言，是为了防止有人「顺手」把它改成 1024 == 1024 而把容量的依据弄反。
        assertEquals(2048, stats.bucketCount,
                "new ConcurrentHashMap<>(1024) 的真实桶数是 2048 —— 构造参数不是桶数");
        assertEquals(1, stats.nonEmptyBins);
    }

    @Test
    void detectsRedBlackTreeBins() {
        // 40 个 hashCode 相同但 equals 不同的 key → 全部落进同一个桶 → 触发树化。
        // 桶里元素超过 8 个、且表长 ≥ 64（new CHM<>(64) 实际给 128）时才会真正转红黑树。
        ConcurrentHashMap<CollidingKey, Integer> map = new ConcurrentHashMap<>(64);
        for (int i = 0; i < 40; i++) {
            map.put(new CollidingKey(1, i), i);
        }
        ChmIntrospector.ChmStats stats = ChmIntrospector.snapshot(map);

        assertEquals(40, map.size(), "40 个 key 必须是不同元素，不能被当成同一个 key 覆盖掉");
        assertEquals(1, stats.treeBinBins, "同 hash 的 40 个 key 应让恰好 1 个桶变成红黑树");
    }

    @Test
    void nullMapDegradesInsteadOfThrowing() {
        ChmIntrospector.ChmStats stats = ChmIntrospector.snapshot(null);
        assertEquals(-1, stats.bucketCount, "取不到时应返回 -1 哨兵值而不是抛异常");
    }

    /**
     * hashCode 固定、equals 按 id 区分 —— 这样才能真的把 40 个 key 塞进同一个桶。
     *
     * <p>⚠️ 如果写成「hashCode 固定、equals 恒 true」，40 次 put 会被 ConcurrentHashMap
     * 当成同一个 key 反复覆盖，桶里只有 1 个元素，永远触发不了树化。
     * 这个错误写法实测踩过，当时差点得出「TreeBin 扫不出来」的错误结论。
     */
    private static final class CollidingKey {

        private final int hash;
        private final int id;

        CollidingKey(int hash, int id) {
            this.hash = hash;
            this.id = id;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof CollidingKey && ((CollidingKey) o).id == this.id;
        }
    }
}

package com.seckill.common.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import javax.annotation.Resource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/** Redis 工具类 常用缓存、锁、过期操作 */
@Component
public class RedisUtil {

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    /** ZSet 的 member 须为纯字符串，避免 Jackson 序列化后与 Redisson 解码不兼容，故热销榜等 ZSet 统一走此模板 */
    @Resource
    private StringRedisTemplate stringRedisTemplate;

    public void set(String key, Object value) {
        redisTemplate.opsForValue().set(key, value);
    }

    // 存值+过期时间
    public void set(String key, Object value, long time, TimeUnit unit) {
        redisTemplate.opsForValue().set(key, value, time, unit);
    }
    //获取对象
    public Map<Object, Object> getHash(String key) {
        return redisTemplate.opsForHash().entries(key);
    }
    //插入列表
    public void leftPush(String key, Object value){
        redisTemplate.opsForList().leftPush(key, value);
    }
    //获取列表
    public List<Object> getList(String key){
        return redisTemplate.opsForList().range(key, 0, -1);
    }
    //移除列表尾部元素并返回
    public Object rightPop(String key){
        return redisTemplate.opsForList().rightPop(key);
    }
    //获取列表长度
    public int getListSize(String key){
        return redisTemplate.opsForList().size(key).intValue();
    }

    // 取值
    public Object get(String key) {
        return redisTemplate.opsForValue().get(key);
    }

    // 删除
    public Boolean delete(String key) {
        return redisTemplate.delete(key);
    }

    // 判断key是否存在
    public Boolean hasKey(String key) {
        return redisTemplate.hasKey(key);
    }

    // 自减（秒杀库存用）
    public Long decrement(String key) {
        return redisTemplate.opsForValue().decrement(key);
    }

    // 自增
    public Long increment(String key) {
        return redisTemplate.opsForValue().increment(key);
    }

    // 自增指定数量
    public Long incrBy(String key, long delta) {
        return redisTemplate.opsForValue().increment(key, delta);
    }

    // 自减指定数量
    public Long decrBy(String key, long delta) {
        return redisTemplate.opsForValue().decrement(key, delta);
    }

    // 执行Lua脚本,支持将多个Redis命令打包成一个原子操作
    public <T> T execute(DefaultRedisScript<T> script, List<String> keys, Object... args) {
        return redisTemplate.execute(script, keys, args);
    }

    // ==================== Hash操作 ====================

    /**
     * Hash获取
     */
    public Object hget(String key, String item) {
        return redisTemplate.opsForHash().get(key, item);
    }

    /**
     * Hash设置
     */
    public void hset(String key, String item, Object value) {
        redisTemplate.opsForHash().put(key, item, value);
    }

    /**
     * Hash设置（带过期时间）
     */
    public void hset(String key, String item, Object value, long time, TimeUnit unit) {
        redisTemplate.opsForHash().put(key, item, value);
        if (time > 0) {
            expire(key, time, unit);
        }
    }

    /**
     * Hash获取所有
     */
    public Map<Object, Object> hmget(String key) {
        return redisTemplate.opsForHash().entries(key);
    }

    /**
     * Hash删除
     */
    public void hdel(String key, Object... item) {
        redisTemplate.opsForHash().delete(key, item);
    }

    /**
     * 设置过期时间
     */
    public Boolean expire(String key, long time, TimeUnit unit) {
        return redisTemplate.expire(key, time, unit);
    }

    /**
     * 删除key
     */
    public Boolean del(String key) {
        return redisTemplate.delete(key);
    }

    // ==================== ZSet（热销榜等，明文 member + score，经 StringRedisTemplate） ====================

    public void zadd(String key, String member, double score) {
        stringRedisTemplate.opsForZSet().add(key, member, score);
    }

    public Long zrem(String key, String... members) {
        if (members == null || members.length == 0) {
            return 0L;
        }
        return stringRedisTemplate.opsForZSet().remove(key, (Object[]) members);
    }

    public Double zIncrementScore(String key, String member, double delta) {
        return stringRedisTemplate.opsForZSet().incrementScore(key, member, delta);
    }

    public Long zcard(String key) {
        return stringRedisTemplate.opsForZSet().zCard(key);
    }

    /**
     * 按 score 从高到低取 member。使用 ZREVRANGE 不带 WITHSCORES，避免部分 Redisson 版本对 WITHSCORES 解码与序列化器冲突。
     */
    public List<String> zRevRangeByRankOrdered(String key, long start, long end) {
        Set<String> members = stringRedisTemplate.opsForZSet().reverseRange(key, start, end);
        if (members == null || members.isEmpty()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(members);
    }
}

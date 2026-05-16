package com.seckill.common.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Lua 脚本配置类
 * 用于创建并执行 Redis Lua 脚本，保证原子性操作
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/21
 * @description TODO: 创建并执行Lua脚本工具类
 */
@Component
public class LuaConfig {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    // 创建Lua脚本对象
    private static final DefaultRedisScript<Long> script = new DefaultRedisScript<>();

    /**
     * 执行 Lua 脚本扣减库存
     *
     * @param key
     *            Redis key
     * @param count
     *            扣减数量
     * @return 执行结果：1成功，0库存不足，-1库存不存在，-2库存值非法，-3扣减值非法
     */
    public Long stock(String key, String count) {
        script.setLocation(new ClassPathResource("lua/stock.lua"));
        script.setResultType(Long.class);
        return stringRedisTemplate.execute(script, Arrays.asList(key), count);
    }

    /**
     * 执行 Lua 脚本归还库存
     *
     * @param key
     *            Redis key
     * @param count
     *            归还数量
     * @return 执行结果：1成功，-1库存不存在
     */
    public Long rollbackStock(String key, String count) {
        script.setLocation(new ClassPathResource("lua/rollbackStock.lua"));
        script.setResultType(Long.class);
        return stringRedisTemplate.execute(script, Arrays.asList(key), count);
    }
}

-- 秒杀库存归还 Lua 脚本
-- 保证原子性
-- KEYS[1]: 库存 key
-- ARGV[1]: 归还数量

-- 获取当前库存
local stock = redis.call('GET', KEYS[1])

-- 库存不存在
if stock == false then
    return -1
end

-- 归还库存
redis.call('INCRBY', KEYS[1], ARGV[1])

-- 归还成功
return 1

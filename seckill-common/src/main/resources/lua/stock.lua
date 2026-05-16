-- 秒杀库存扣减 Lua 脚本
-- 保证原子性：查询+判断+扣减 三步操作一次完成
-- KEYS[1]: 库存 key
-- ARGV[1]: 扣减数量

-- 获取当前库存
local stock = redis.call('GET', KEYS[1])

-- 库存不存在
if stock == false then
    return -1
end

-- 判断库存是否为数字
if tonumber(stock) == nil then
    return -2
end

-- 判断扣减数量是否为数字
if tonumber(ARGV[1]) == nil then
    return -3
end

-- 库存不足
if tonumber(stock) < tonumber(ARGV[1]) then
    return 0
end

-- 扣减库存
redis.call('DECRBY', KEYS[1], ARGV[1])

-- 扣减成功
return 1

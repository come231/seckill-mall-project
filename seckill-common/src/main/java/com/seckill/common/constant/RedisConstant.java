package com.seckill.common.constant;

/**
 * Redis 常量
 * 统一管理 key，防止 key 重复和冲突
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/18
 * @description TODO: Redis 常量定义
 */
public class RedisConstant {

    /**
     * 商品详情缓存 key 前缀
     */
    public static final String PRODUCT_KEY = "product:";

    /**
     * 热销商品榜（Zset：member=商品ID 明文字符串，score=销量；需用 StringRedisTemplate 存取，与 JSON 序列化的 RedisTemplate 不混用）
     */
    public static final String PRODUCT_HOT_SALES_ZSET = "product:hot:sales:rank";

    /**
     * 分布式锁 key 前缀
     */
    public static final String LOCK_KEY = "lock:";

    /**
     * 库存扣减 MQ 消费幂等：与订单号绑定，用 Redisson 互斥，避免多实例/重试重复执行
     */
    public static final String LOCK_STOCK_DEDUCT_MSG = LOCK_KEY + "stock:deduct:msg:";

    /** 单商品库存预热互斥，与库存服务 warmStock 中 lock key 一致 */
    public static final String LOCK_STOCK_WARM = LOCK_KEY + "stock:warm:";

    /**
     * 秒杀库存 key 前缀
     */
    public static final String SECKILL_STOCK = "seckill:stock:";

    /**
     * 库存预热 key 前缀
     */
    public static final String WARM_STOCK = "warm:stock:";

    /**
     * DB 无库存记录时的空值标记，短 TTL，防止缓存穿透
     */
    public static final String SECKILL_STOCK_NULL = "seckill:stock:null:";

    /**
     * RocketMQ 本地事务执行中标记（防回查误判）
     */
    public static final String ORDER_TX_PREFIX = "seckill:order:tx:";

    /**
     * 订单事务标记 TTL（秒）
     */
    public static final long ORDER_TX_PREPARE_TTL_SEC = 30L;

    /**
     * 默认过期时间（分钟）
     */
    public static final Long EXPIRE = 30L;

    /**
     * 订单行快照 key 前缀（后接 orderNo），订单服务写入、支付补全明细用
     */
    public static final String ORDER_LINES_SNAPSHOT = "seckill:order:lines:";

    /**
     * 库存同步幂等 key 前缀（后接 orderNo 或 orderNo:batch）
     */
    public static final String ORDER_STOCK_SYNC_PROCESSED = "seckill:order:processed:";

    /**
     * 购物车订单按行扣 DB 库存幂等：后接 orderNo:productId
     */
    public static final String ORDER_STOCK_LINE_PROCESSED = "seckill:order:stock:line:";

    /**
     * 购物车整单 DB 扣减成功标记：后接 orderNo（列表一条消息幂等）
     */
    public static final String ORDER_STOCK_CART_BATCH_DONE = "seckill:order:stock:cart:batch:done:";

    /**
     * 订单行快照 TTL（天）
     */
    public static final long ORDER_LINES_SNAPSHOT_TTL_DAYS = 7L;

    /**
     * 分布式锁默认过期时间（小时）
     */
    public static final long LOCK_EXPIRE_HOURS = 24;

    //扣减消息队列
    public static final String STOCK_QUEUE = "stock_queue:stocks";
    //扣减消息死信队列
    public static final String DELAY_QUEUE = "delay_queue:stocks";

}

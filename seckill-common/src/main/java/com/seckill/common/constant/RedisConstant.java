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

    /** 批量库存消费者共享队列锁：保护“读尾部批次 → 扣库存 → 弹出确认”的完整过程。 */
    public static final String LOCK_STOCK_BATCH_QUEUE = LOCK_KEY + "stock:batch:queue";

    /** 单商品库存预热互斥，与库存服务 warmStock 中 lock key 一致 */
    public static final String LOCK_STOCK_WARM = LOCK_KEY + "stock:warm:";

    /**
     * 秒杀库存 key 前缀
     */
    public static final String SECKILL_STOCK = "seckill:stock:";

    /**
     * DB 无库存记录时的空值标记，短 TTL，防止缓存穿透
     */
    public static final String SECKILL_STOCK_NULL = "seckill:stock:null:";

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
     * 订单库存标记 TTL（天）。要覆盖"下单后很久才取消"：取消时靠标记判断 DB 库存扣没扣过。
     */
    public static final long ORDER_STOCK_MARK_TTL_DAYS = 7L;

    /**
     * @deprecated 购物车整单旧幂等标记，已并入 {@link #ORDER_STOCK_SYNC_PROCESSED}；
     *             仅 RedisReservationLedger 在过渡期（上线后 24 小时）兼容读取，之后可删。
     */
    @Deprecated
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

}

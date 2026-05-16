package com.seckill.common.constant;

/**
 * 全局常量类
 * 定义系统级别的公共常量
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 公有的常量
 */
public class GlobalConstant {

    /**
     * 乐观锁扣减库存的最大重试次数
     */
    public static final Integer MAX_COUNT = 3;

    /**
     * 商品库存 Redis key 前缀
     */
    public static final String PRODUCT_STOCK_KEY = "product:stock:";
    /**
     * 购买商品
     */
    public static final String PRODUCT_BUY = "product:buy:";

    /**
     * 布隆过滤器 key
     */
    public static final String PRODUCT_BLOOM_FILTER = "product:bloom:filter";

    /**
     * 分布式锁默认过期时间（小时）
     */
    public static final long LOCK_EXPIRE_HOURS = 24;
}

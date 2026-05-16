package com.seckill.common.constant;

/**
 * RocketMQ Topic / ConsumerGroup 统一定义
 * 避免各服务硬编码分散、易不一致
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: RocketMQ 常量定义
 */
public final class RocketMqConstant {

    private RocketMqConstant() {
    }

    // ---------- Topics ----------

    /**
     * 商品订单创建 Topic
     */
    public static final String ORDER_CREATE_TOPIC = "order-create-topic";

    /**
     * 秒杀库存扣减 Topic（与 {@link #STOCK_CONSUMER_GROUP} 配套，仅秒杀半消息）
     */
    public static final String STOCK_DEDUCT_TOPIC = "stock-deduct-topic";

    /**
     * 购物车订单：按商品行异步扣减 DB 库存 Topic（与秒杀 Topic 隔离）
     */
    public static final String CART_STOCK_DEDUCT_TOPIC = "cart-stock-deduct-topic";

    /**
     * 订单详情写入 Topic
     */
    public static final String ORDER_ITEM_TOPIC = "order-item-topic";

    /**
     * 订单取消通知 Topic（延迟消息）
     */
    public static final String ORDER_DELAY_TOPIC = "order-delay-topic";

    /**
     * 订单成功通知 Topic
     */
    public static final String ORDER_SUCCESS_TOPIC = "order-success-topic";

    /**
     * 订单支付成功通知 Topic
     */
    public static final String ORDER_PAY_TOPIC = "order-pay-topic";

    /**
     * 订单发货通知 Topic
     */
    public static final String ORDER_DELIVER_TOPIC = "order-deliver-topic";

    // ---------- Consumer groups ----------

    /**
     * 库存扣减消费者组
     */
    public static final String STOCK_CONSUMER_GROUP = "stock-consumer-group";

    /**
     * 购物车库存扣减消费者组（独立组，与秒杀消费分离）
     */
    public static final String CART_STOCK_CONSUMER_GROUP = "cart-stock-consumer-group";

    /**
     * 死信 Topic 固定为 {@code %DLQ%} + 消费组名
     * 修改 {@link #STOCK_CONSUMER_GROUP} 时需同步此处
     */
    public static final String STOCK_DLQ_TOPIC = "%DLQ%stock-consumer-group";

    /**
     * 库存死信队列消费者组
     */
    public static final String STOCK_DLQ_CONSUMER_GROUP = "stock-dlq-consumer-group";

    /**
     * 订单延迟队列消费组
     */
    public static final String ORDER_DELAY_CONSUMER_GROUP = "order-delay-consumer-group";

    /**
     * 订单详情消费组
     */
    public static final String ORDER_ITEM_CONSUMER_GROUP = "order-item-consumer-group";

    /**
     * 订单创建通知组
     */
    public static final String NOTICE_ORDER_CREATED_GROUP = "notice-order-created-group";

    /**
     * 订单支付通知组
     */
    public static final String NOTICE_ORDER_PAID_GROUP = "notice-order-paid-group";

    /**
     * 订单发货通知组
     */
    public static final String NOTICE_ORDER_DELIVERED_GROUP = "notice-order-delivered-group";
}

-- ============================================
-- 购物车表结构设计 (cart_item)
-- 支撑亿级用户、十万级QPS的购物车系统
-- ============================================

-- 购物车表（冷数据存储）
-- 存储3个月前不常访问的购物车数据，用于数据持久化和兜底
CREATE TABLE IF NOT EXISTS `cart_item` (
    `id`                    BIGINT UNSIGNED     NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `user_id`               BIGINT UNSIGNED     NOT NULL DEFAULT 0 COMMENT '用户ID',
    `product_id`            BIGINT UNSIGNED     NOT NULL DEFAULT 0 COMMENT '商品ID',
    `sku_id`                BIGINT UNSIGNED     NOT NULL DEFAULT 0 COMMENT 'SKU ID（支持多规格）',
    `product_name`          VARCHAR(200)        NOT NULL DEFAULT '' COMMENT '商品名称（快照，防商品修改后不一致）',
    `product_image`         VARCHAR(500)        NOT NULL DEFAULT '' COMMENT '商品图片URL',
    `price`                 DECIMAL(10, 2)      NOT NULL DEFAULT 0.00 COMMENT '加入购物车时的价格（快照）',
    `quantity`              INT UNSIGNED        NOT NULL DEFAULT 0 COMMENT '商品数量',
    `selected`            TINYINT UNSIGNED    NOT NULL DEFAULT 1 COMMENT '是否选中：0-未选中，1-已选中',
    `product_status`        TINYINT UNSIGNED    NOT NULL DEFAULT 1 COMMENT '商品状态：0-下架，1-上架（快照）',
    `stock_num`             INT UNSIGNED        NOT NULL DEFAULT 0 COMMENT '库存数量（缓存，非实时）',
    `create_time`           DATETIME            NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`           DATETIME            NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`               TINYINT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '是否删除：0-未删除，1-已删除（软删除）',

    PRIMARY KEY (`id`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_user_product` (`user_id`, `product_id`),
    KEY `idx_create_time` (`create_time`),
    KEY `idx_deleted` (`deleted`)

) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='购物车表（冷数据存储）';


-- ============================================
-- 购物车表分区设计（可选，用于超大规模数据）
-- 按 user_id % 128 进行分区，支持水平扩展
-- ============================================

-- 如果数据量巨大，建议使用分区表
-- CREATE TABLE IF NOT EXISTS `cart_item` (
--     ... 同上 ...
-- ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='购物车表（分区）'
-- PARTITION BY HASH(user_id % 128)
-- PARTITIONS 128;


-- ============================================
-- 购物车相关索引优化建议
-- ============================================

-- 查询用户购物车列表（高频查询）
-- SELECT * FROM cart_item WHERE user_id = ? AND deleted = 0 ORDER BY create_time DESC;
-- 已有索引：idx_user_id

-- 查询特定商品是否在购物车中（添加商品时检查）
-- SELECT * FROM cart_item WHERE user_id = ? AND product_id = ? AND deleted = 0;
-- 已有索引：idx_user_product

-- 清理过期购物车数据（定时任务）
-- DELETE FROM cart_item WHERE create_time < DATE_SUB(NOW(), INTERVAL 3 MONTH);
-- 已有索引：idx_create_time


-- ============================================
-- 购物车表数据清理策略
-- ============================================

-- 1. 软删除标记（业务层删除时使用）
-- UPDATE cart_item SET deleted = 1 WHERE id = ?;

-- 2. 物理删除过期数据（定时任务，每天凌晨执行）
-- 删除3个月前的已软删除数据
-- DELETE FROM cart_item
-- WHERE deleted = 1
--   AND update_time < DATE_SUB(NOW(), INTERVAL 3 MONTH);

-- 3. 归档策略（可选）
-- 将3个月前的活跃数据归档到历史表 cart_item_history
-- INSERT INTO cart_item_history SELECT * FROM cart_item
-- WHERE create_time < DATE_SUB(NOW(), INTERVAL 3 MONTH);
-- DELETE FROM cart_item WHERE create_time < DATE_SUB(NOW(), INTERVAL 3 MONTH);


-- ============================================
-- 购物车表初始化数据（可选）
-- ============================================

-- 如果需要测试数据，可以插入示例
-- INSERT INTO `cart_item` (`user_id`, `product_id`, `sku_id`, `product_name`, `product_image`, `price`, `quantity`, `selected`, `product_status`, `stock_num`)
-- VALUES
--     (1, 1001, 0, 'iPhone 15 Pro', '/images/iphone15.jpg', 8999.00, 1, 1, 1, 100),
--     (1, 1002, 0, 'MacBook Pro 14', '/images/macbook.jpg', 14999.00, 1, 0, 1, 50),
--     (2, 1001, 0, 'iPhone 15 Pro', '/images/iphone15.jpg', 8999.00, 2, 1, 1, 100);


-- ============================================
-- 购物车表与Redis的同步说明
-- ============================================

-- 1. 写入策略：
--    - 用户操作时：先写 Redis，再异步写 MySQL（MQ/定时任务）
--    - Redis Key: cart:user:{userId}
--    - Redis 过期：90天

-- 2. 读取策略：
--    - 优先从 Redis 读取
--    - Redis 未命中时，从 MySQL 读取并回写 Redis

-- 3. 一致性保障：
--    - 最终一致性，允许秒级延迟
--    - 定时任务每天同步 Redis 到 MySQL
--    - 用户主动查看购物车时触发同步


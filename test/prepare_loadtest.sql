-- ============================================================================
-- mall-seckill k6 压测前数据准备 SQL（幂等，可重复执行）
-- 1) 批量生成 500 个独立压测账号：load_user_001 ~ load_user_500，密码均为 123456
--    MD5('123456') = 'e10adc3949ba59abbe56e057f20f883e'
-- 2) 清理压测用户的历史订单与明细，重置压测商品（默认 id=9）库存
-- ============================================================================

USE seckill_cloud;

-- 1. 生成 1..500 的压测用户（纯标准 SQL 笛卡尔积，兼容所有 MySQL 版本，已存在则跳过）
INSERT IGNORE INTO sys_user (username, password, phone, status, create_time, update_time)
SELECT
    CONCAT('load_user_', LPAD(n, 3, '0')) AS username,
    'e10adc3949ba59abbe56e057f20f883e'    AS password,
    CONCAT('1390000', LPAD(n, 4, '0'))    AS phone,
    1                                     AS status,
    NOW()                                 AS create_time,
    NOW()                                 AS update_time
FROM (
    SELECT (h.d * 100 + t.d * 10 + u.d + 1) AS n
    FROM (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4) h
    CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) t
    CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) u
) seq
WHERE n <= 500;

-- 2. 清理压测账号历史订单明细与订单主表（不影响原有业务用户数据）
DELETE oi FROM order_item oi
JOIN `order` o ON oi.order_id = o.id
JOIN sys_user u ON o.user_id = u.id
WHERE u.username LIKE 'load_user_%';

DELETE o FROM `order` o
JOIN sys_user u ON o.user_id = u.id
WHERE u.username LIKE 'load_user_%';

-- 3. 确保压测商品（id=9）处于上架状态，并重置库存为 500 件（按需调整）
UPDATE product SET status = 1 WHERE id = 9;
UPDATE stock SET stock_num = 500, seckill_stock = 500 WHERE product_id = 9;

-- 4. 输出准备结果确认
SELECT COUNT(*) AS load_user_count FROM sys_user WHERE username LIKE 'load_user_%';
SELECT product_id, stock_num, seckill_stock FROM stock WHERE product_id = 9;

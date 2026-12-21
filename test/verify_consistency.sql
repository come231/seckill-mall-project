USE seckill_cloud;

SET @target_product_id = 9;
SET @initial_stock = 500;

SELECT
    o.status,
    COUNT(*) AS order_count
FROM `order` o
JOIN sys_user u ON o.user_id = u.id
WHERE u.username LIKE 'load_user_%'
GROUP BY o.status
ORDER BY o.status;

SELECT
    @target_product_id AS product_id,
    @initial_stock AS initial_stock,
    s.stock_num AS db_remaining_stock,
    (@initial_stock - s.stock_num) AS db_deducted_stock,
    IFNULL(ord.valid_order_count, 0) AS valid_order_count,
    IFNULL(item.valid_item_qty, 0) AS valid_item_qty,
    CASE
        WHEN s.stock_num < 0 THEN 'FAIL: NEGATIVE_STOCK'
        WHEN (@initial_stock - s.stock_num) <> IFNULL(ord.valid_order_count, 0) THEN 'WARN: ORDER_VS_STOCK_DIFF'
        WHEN IFNULL(ord.valid_order_count, 0) > @initial_stock THEN 'FAIL: OVERSOLD'
        ELSE 'PASS: OVERSOLD=0'
    END AS audit_result
FROM stock s
LEFT JOIN (
    SELECT COUNT(*) AS valid_order_count
    FROM `order` o
    JOIN sys_user u ON o.user_id = u.id
    WHERE u.username LIKE 'load_user_%' AND o.status IN (0, 1, 3)
) ord ON 1 = 1
LEFT JOIN (
    SELECT SUM(oi.buy_num) AS valid_item_qty
    FROM order_item oi
    JOIN `order` o ON oi.order_id = o.id
    JOIN sys_user u ON o.user_id = u.id
    WHERE u.username LIKE 'load_user_%'
      AND oi.product_id = @target_product_id
      AND o.status IN (0, 1, 3)
) item ON 1 = 1
WHERE s.product_id = @target_product_id;

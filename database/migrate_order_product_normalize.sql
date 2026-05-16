-- 将已有库结构对齐：订单主表去掉商品字段；商品表去掉库存字段（库存仅在 stock 表）。
-- 执行前请备份。若 order 中仍有数据但 order_item 未同步，请先补齐明细再执行 DROP COLUMN。

USE `seckill_cloud`;

ALTER TABLE `order`
    DROP COLUMN `product_id`,
    DROP COLUMN `price`,
    DROP COLUMN `buy_num`;

ALTER TABLE `product`
    DROP COLUMN `stock`,
    DROP COLUMN `seckill_stock`;

-- ============================================================================
-- 开发/演示用测试数据:给同一个用户灌一批「横跨近 40 天」的订单
--
-- 为什么需要这份文件:
--   仓库自带的 secill_cloud.sql 只种了 3 单、全是 2026-03-16、且一人一单
--   (user1 已支付 / user2 待支付 / user3 已取消)。而客服的「查本账户订单」
--   新功能主打按时间区间和按商品名筛选 —— 拿这份老数据演示,任何日期区间
--   (上周/这个月/最近7天)都命中不到任何订单,「查询成功但返回空」看起来
--   就像过滤条件写错了,排查方向会被带偏。
--
-- 本文件做什么:
--   只给 user_id = 1 灌 5 单,下单时间用 NOW() 往前推 1/3/10/20/40 天,
--   覆盖「近7天」「本月」「上月」三档区间;并覆盖 已支付/待支付/已取消/已完成
--   四种状态(特意留一单已取消,用来验证「未取消订单合计」这个金额口径)。
--
-- 用法(幂等,可反复执行):
--   mysql -u root -p --default-character-set=utf8mb4 seckill_cloud < database/dev_seed_my_orders.sql
--   ⚠️ 必须带 --default-character-set=utf8mb4:中文版 Windows 的 mysql 客户端默认
--      GBK,而本文件是 UTF-8,不加会报 "Incorrect string value ... for column 'product_name'"。
--
-- 注意:
--   1. 用 NOW() 相对时间而不是硬编码日期 —— 硬编码的种子数据过期后又会变成
--      「怎么查都是空」,这正是本文件要解决的问题。
--   2. 清理旧数据按 order_no LIKE 'DEVORD%' 这个标记删,**不按 id 区间删**:
--      id 区间(哪怕 100~199)在当前 dev 库看着安全,但真实订单 id 是自增的,
--      库用久了必然长进这个区间,那时重跑本文件就会静默删掉真实订单。
--   3. 同理,订单 id 取 900001 起这种不可能是真实自增 id 的高位段。
--   4. 商品名/价格快照取自 secill_cloud.sql 里 product 表(id 7~12),
--      保证「按商品名模糊查订单」有真实可命中的词。
--   5. 只动 dev 库。
-- ============================================================================

USE `seckill_cloud`;

-- 先清掉本文件上一轮灌的数据(幂等;按订单号前缀精确匹配,不会碰到真实订单)
DELETE FROM `order_item` WHERE `order_no` LIKE 'DEVORD%';
DELETE FROM `order`      WHERE `order_no` LIKE 'DEVORD%';

-- ---------------------------------------------------------------------------
-- 订单主表:5 单,时间摊在近 40 天内
--
--   订单号         距今      状态              商品                演示用途
--   DEVORD0001     1 天     1 已支付           无线蓝牙耳机        「近7天」命中
--   DEVORD0002     3 天     0 待支付           机械键盘            「近7天」命中 + 待支付话术
--   DEVORD0003    10 天     1 已支付           小米15 + 耳机×2     「本月」命中 + 一单多商品
--   DEVORD0004    20 天     2 已取消           27寸 2K 显示器      验证「未取消合计」不含它
--   DEVORD0005    40 天     3 已完成           华为 Mate 70        「上月」命中 + 完成态话术
-- ---------------------------------------------------------------------------
INSERT INTO `order` (`id`, `order_no`, `user_id`, `total_amount`, `STATUS`, `pay_time`, `create_time`, `update_time`) VALUES
(900001, 'DEVORD0001', 1, '299.00',  1, DATE_SUB(NOW(), INTERVAL 1 DAY),  DATE_SUB(NOW(), INTERVAL 1 DAY),  DATE_SUB(NOW(), INTERVAL 1 DAY)),
(900002, 'DEVORD0002', 1, '199.00',  0, NULL,                              DATE_SUB(NOW(), INTERVAL 3 DAY),  DATE_SUB(NOW(), INTERVAL 3 DAY)),
(900003, 'DEVORD0003', 1, '4597.00', 1, DATE_SUB(NOW(), INTERVAL 10 DAY), DATE_SUB(NOW(), INTERVAL 10 DAY), DATE_SUB(NOW(), INTERVAL 10 DAY)),
(900004, 'DEVORD0004', 1, '899.00',  2, NULL,                              DATE_SUB(NOW(), INTERVAL 20 DAY), DATE_SUB(NOW(), INTERVAL 20 DAY)),
(900005, 'DEVORD0005', 1, '4999.00', 3, DATE_SUB(NOW(), INTERVAL 39 DAY), DATE_SUB(NOW(), INTERVAL 40 DAY), DATE_SUB(NOW(), INTERVAL 40 DAY));

-- ---------------------------------------------------------------------------
-- 订单明细
--   金额口径与自带数据一致:order.total_amount = Σ order_item.total_amount,
--   而 order_item.total_amount = product_price × buy_num(快照原价,不含秒杀减免);
--   seckill_price 是「下过秒杀单」的痕迹,用来验证客服优先报秒杀价。
-- ---------------------------------------------------------------------------
INSERT INTO `order_item` (`id`, `order_id`, `order_no`, `user_id`, `product_id`, `product_name`, `product_image`, `product_price`, `seckill_price`, `buy_num`, `total_amount`, `create_time`) VALUES
-- 1 天前:耳机(299 原价 / 199 秒杀)
(900001, 900001, 'DEVORD0001', 1, 10, '无线蓝牙耳机',   'https://picsum.photos/seed/earphone/400/400', '299.00',  '199.00',  1, '299.00',  DATE_SUB(NOW(), INTERVAL 1 DAY)),
-- 3 天前:机械键盘(未支付)
(900002, 900002, 'DEVORD0002', 1, 11, '机械键盘',       'https://picsum.photos/seed/keyboard/400/400', '199.00',  '0.00',    1, '199.00',  DATE_SUB(NOW(), INTERVAL 3 DAY)),
-- 10 天前:一单两件 —— 验证「按商品名命中会连同一单里的其它商品一起列出」
(900003, 900003, 'DEVORD0003', 1, 9,  '小米 15',        'https://picsum.photos/seed/mi15/400/400',     '3999.00', '3499.00', 1, '3999.00', DATE_SUB(NOW(), INTERVAL 10 DAY)),
(900004, 900003, 'DEVORD0003', 1, 10, '无线蓝牙耳机',   'https://picsum.photos/seed/earphone/400/400', '299.00',  '199.00',  2, '598.00',  DATE_SUB(NOW(), INTERVAL 10 DAY)),
-- 20 天前:已取消 —— 用来验证「未取消订单的金额合计」不把它算进去
(900005, 900004, 'DEVORD0004', 1, 12, '27寸 2K 显示器', 'https://picsum.photos/seed/monitor/400/400',  '899.00',  '0.00',    1, '899.00',  DATE_SUB(NOW(), INTERVAL 20 DAY)),
-- 40 天前:已完成
(900006, 900005, 'DEVORD0005', 1, 8,  '华为 Mate 70',   'https://picsum.photos/seed/mate70/400/400',   '4999.00', '4199.00', 1, '4999.00', DATE_SUB(NOW(), INTERVAL 40 DAY));

-- ---------------------------------------------------------------------------
-- 自检:执行完可以跑这几条,确认灌进去了
--   ⚠️ 下面括号里的期望值按「只灌了本文件」算。当前 dev 库里 user_id=1 本来就有
--      若干真实订单(id 3302270 起),那些也会被算进去,数值只会更大 ——
--      对不上不代表灌失败,用 WHERE order_no LIKE 'DEVORD%' 单独看本文件的数据更清楚。
-- ---------------------------------------------------------------------------
-- 本文件灌的 5 单(只数 DEVORD):
--   SELECT id, order_no, STATUS, create_time FROM `order`
--    WHERE user_id = 1 AND order_no LIKE 'DEVORD%' ORDER BY create_time DESC;
-- 近 7 天(本文件应命中 2 单:DEVORD0001 / DEVORD0002):
--   SELECT order_no, create_time FROM `order`
--    WHERE user_id = 1 AND order_no LIKE 'DEVORD%'
--      AND create_time >= DATE_SUB(CURDATE(), INTERVAL 7 DAY);
-- 未取消订单合计(只看本文件应为 299+199+4597+4999 = 10094.00;不含已取消的 899.00):
--   注意「未取消」包含待支付的 0 和已完成的 3 —— 它不等于「用户已花的钱」,
--   这也是客服话术必须说「未取消订单的合计」而不是「你一共花了」的原因。
--   SELECT SUM(total_amount) FROM `order`
--    WHERE user_id = 1 AND order_no LIKE 'DEVORD%' AND STATUS <> 2;
-- 按商品名模糊(应命中 DEVORD0003;它含耳机,还会带出同单的小米 15):
--   SELECT DISTINCT order_no FROM order_item
--    WHERE user_id = 1 AND product_name LIKE '%耳机%' AND order_no LIKE 'DEVORD%';


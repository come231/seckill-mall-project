/*
SQLyog Ultimate v12.08 (64 bit)
MySQL - 8.0.28 : Database - seckill_cloud
*********************************************************************
*/


/*!40101 SET NAMES utf8 */;

/*!40101 SET SQL_MODE=''*/;

/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
CREATE DATABASE /*!32312 IF NOT EXISTS*/`seckill_cloud` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci */ /*!80016 DEFAULT ENCRYPTION='N' */;

USE `seckill_cloud`;

/*Table structure for table `sys_operation_log` */

DROP TABLE IF EXISTS `sys_operation_log`;

CREATE TABLE `sys_operation_log` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`     BIGINT       DEFAULT NULL  COMMENT '操作用户ID(匿名操作可为空)',
  `username`    VARCHAR(64)  DEFAULT NULL  COMMENT '操作用户名(冗余,便于检索)',
  `role`        VARCHAR(32)  NOT NULL      COMMENT '角色: admin / user / anonymous',
  `module`      VARCHAR(64)  NOT NULL      COMMENT '操作模块: 商品/订单/库存/用户/通知/登录/注册',
  `action`      VARCHAR(64)  NOT NULL      COMMENT '操作动作: 创建/更新/删除/查询/下单/支付/取消/登录/注册/导出',
  `description` VARCHAR(512) DEFAULT NULL  COMMENT '操作描述(可空,由 AOP 自动填充)',
  `target_id`   VARCHAR(128) DEFAULT NULL  COMMENT '操作目标ID(商品ID/订单号/用户ID等)',
  `ip`          VARCHAR(64)  DEFAULT NULL  COMMENT '请求来源IP',
  `request_uri` VARCHAR(256) DEFAULT NULL  COMMENT '请求路径',
  `method`      VARCHAR(16)  DEFAULT NULL  COMMENT 'HTTP 方法',
  `params`      TEXT         DEFAULT NULL  COMMENT '请求参数(关键字段,不存密码等敏感信息)',
  `status`      TINYINT      DEFAULT 1     COMMENT '操作结果: 1=成功 0=失败',
  `error_msg`   VARCHAR(512) DEFAULT NULL  COMMENT '失败原因',
  `cost_ms`     BIGINT       DEFAULT NULL  COMMENT '耗时(毫秒)',
  `create_time` DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_id`     (`user_id`),
  KEY `idx_module`      (`module`),
  KEY `idx_action`      (`action`),
  KEY `idx_role`        (`role`),
  KEY `idx_create_time` (`create_time`),
  KEY `idx_status`      (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='操作日志表';

/*Data for the table `sys_operation_log` */

/*Table structure for table `order` */

DROP TABLE IF EXISTS `order`;

CREATE TABLE `order` (
                         `id` bigint NOT NULL AUTO_INCREMENT COMMENT '订单ID',
                         `order_no` varchar(64) NOT NULL COMMENT '订单编号',
                         `user_id` bigint NOT NULL COMMENT '用户ID',
                         `total_amount` decimal(10,2) NOT NULL COMMENT '订单总金额（明细汇总）',
                         `STATUS` tinyint DEFAULT '0' COMMENT '订单状态 0-待支付 1-已支付 2-已取消 3-已完成',
                         `pay_time` datetime DEFAULT NULL COMMENT '支付时间',
                         `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
                         `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                         PRIMARY KEY (`id`),
                         UNIQUE KEY `order_no` (`order_no`),
                         KEY `idx_user_id` (`user_id`),
                         KEY `idx_order_no` (`order_no`),
                         KEY `idx_status` (`STATUS`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单主表（商品明细见 order_item）';

/*Data for the table `order` */

insert  into `order`(`id`,`order_no`,`user_id`,`total_amount`,`STATUS`,`pay_time`,`create_time`,`update_time`) values (1,'ORD202603130001',1,'5999.00',1,'2026-03-13 10:00:00','2026-03-16 11:33:42','2026-03-16 17:54:25'),(2,'ORD202603130002',2,'4999.00',0,NULL,'2026-03-16 11:33:42','2026-03-16 17:54:27'),(3,'ORD202603130003',3,'199.00',2,NULL,'2026-03-16 11:33:42','2026-03-16 17:54:33');

/*Table structure for table `order_item` */

DROP TABLE IF EXISTS `order_item`;

CREATE TABLE `order_item` (
                              `id` bigint NOT NULL AUTO_INCREMENT COMMENT '订单详情ID',
                              `order_id` bigint NOT NULL COMMENT '订单主表ID',
                              `order_no` varchar(64) NOT NULL COMMENT '订单编号',
                              `user_id` bigint NOT NULL COMMENT '用户ID',
                              `product_id` bigint NOT NULL COMMENT '商品ID',
                              `product_name` varchar(255) NOT NULL COMMENT '商品名称（快照，防止商品后续改名）',
                              `product_image` varchar(255) DEFAULT NULL COMMENT '商品图片',
                              `product_price` decimal(10,2) NOT NULL COMMENT '商品单价（下单时快照）',
                              `seckill_price` decimal(10,2) DEFAULT '0.00' COMMENT '秒杀价格（下单时快照）',
                              `buy_num` int NOT NULL DEFAULT '1' COMMENT '购买数量',
                              `total_amount` decimal(10,2) NOT NULL COMMENT '商品小计金额',
                              `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                              PRIMARY KEY (`id`),
                              KEY `idx_order_id` (`order_id`),
                              KEY `idx_order_no` (`order_no`),
                              KEY `idx_user_id` (`user_id`),
                              KEY `idx_product_id` (`product_id`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单详情表';

/*Data for the table `order_item` */

insert  into `order_item`(`id`,`order_id`,`order_no`,`user_id`,`product_id`,`product_name`,`product_image`,`product_price`,`seckill_price`,`buy_num`,`total_amount`,`create_time`) values (1,1,'ORD202603130001',1,7,'Apple iPhone 16','https://picsum.photos/seed/iphone16/400/400','5999.00','4999.00',1,'5999.00','2026-03-16 21:56:41'),(2,2,'ORD202603130002',2,8,'华为 Mate 70','https://picsum.photos/seed/mate70/400/400','4999.00','4199.00',1,'4999.00','2026-03-16 21:56:41'),(3,3,'ORD202603130003',3,10,'无线蓝牙耳机','https://picsum.photos/seed/earphone/400/400','299.00','199.00',1,'199.00','2026-03-16 21:56:41');

/*Table structure for table `product` */

DROP TABLE IF EXISTS `product`;

CREATE TABLE `product` (
                           `id` bigint NOT NULL AUTO_INCREMENT COMMENT '商品ID',
                           `product_name` varchar(100) NOT NULL COMMENT '商品名称',
                           `price` decimal(10,2) NOT NULL COMMENT '商品价格',
                           `description` text COMMENT '商品描述',
                           `STATUS` tinyint DEFAULT '1' COMMENT '状态 0-下架 1-上架',
                           `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
                           `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                           `image` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '主图URL',
                           `category_id` bigint DEFAULT '0' COMMENT '商品分类ID',
                           `num` bigint DEFAULT NULL COMMENT '销量',
                           `seckill_price` decimal(10,2) DEFAULT '0.00' COMMENT '秒杀价格',
                           `brand` varchar(50) DEFAULT NULL COMMENT '品牌',
                           PRIMARY KEY (`id`),
                           KEY `idx_status` (`STATUS`)
) ENGINE=InnoDB AUTO_INCREMENT=13 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品表（库存见 stock 表）';

/*Data for the table `product` */

insert  into `product`(`id`,`product_name`,`price`,`description`,`STATUS`,`create_time`,`update_time`,`image`,`category_id`,`num`,`seckill_price`,`brand`) values (7,'Apple iPhone 16','5999.00','最新款苹果手机，性能强劲',1,'2026-03-16 17:53:09','2026-03-16 19:22:32','https://picsum.photos/seed/iphone16/400/400',5,5,'4999.00','Apple'),(8,'华为 Mate 70','4999.00','华为旗舰手机，鸿蒙系统',1,'2026-03-16 17:53:09','2026-03-16 21:33:16','https://picsum.photos/seed/mate70/400/400',6,6,'4199.00','华为'),(9,'小米 15','3999.00','性价比旗舰，骁龙8至尊版',1,'2026-03-16 17:53:09','2026-03-16 19:22:35','https://picsum.photos/seed/mi15/400/400',6,7,'3299.00','小米'),(10,'无线蓝牙耳机','299.00','降噪长续航蓝牙耳机',1,'2026-03-16 17:53:09','2026-03-16 19:22:37','https://picsum.photos/seed/earphone/400/400',10,8,'199.00',NULL),(11,'机械键盘','199.00','青轴机械键盘，办公游戏',1,'2026-03-16 17:53:09','2026-03-16 19:22:38','https://picsum.photos/seed/keyboard/400/400',9,3,'149.00',NULL),(12,'27寸 2K 显示器','899.00','高色域护眼显示器',1,'2026-03-16 17:53:09','2026-03-16 19:22:41','https://picsum.photos/seed/monitor/400/400',8,10,'799.00',NULL);

/*Table structure for table `product_category` */

DROP TABLE IF EXISTS `product_category`;

CREATE TABLE `product_category` (
                                    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '分类ID',
                                    `category_name` varchar(50) NOT NULL COMMENT '分类名称',
                                    `parent_id` bigint DEFAULT '0' COMMENT '父分类ID，0=顶级分类',
                                    `sort` int DEFAULT '0' COMMENT '排序号，数字越小越靠前',
                                    `status` tinyint DEFAULT '1' COMMENT '状态 0-禁用 1-启用',
                                    `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                                    `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                                    PRIMARY KEY (`id`),
                                    KEY `idx_parent_id` (`parent_id`),
                                    KEY `idx_status` (`status`)
) ENGINE=InnoDB AUTO_INCREMENT=12 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品分类表';

/*Data for the table `product_category` */

insert  into `product_category`(`id`,`category_name`,`parent_id`,`sort`,`status`,`create_time`,`update_time`) values (1,'手机数码',0,1,1,'2026-03-16 17:51:57','2026-03-16 17:51:57'),(2,'电脑办公',0,2,1,'2026-03-16 17:51:57','2026-03-16 17:51:57'),(3,'影音娱乐',0,3,1,'2026-03-16 17:51:57','2026-03-16 17:51:57'),(4,'智能设备',0,4,1,'2026-03-16 17:51:57','2026-03-16 17:51:57'),(5,'苹果手机',1,1,1,'2026-03-16 17:51:57','2026-03-16 17:51:57'),(6,'安卓手机',1,2,1,'2026-03-16 17:51:57','2026-03-16 17:51:57'),(7,'笔记本电脑',2,1,1,'2026-03-16 17:51:57','2026-03-16 17:51:57'),(8,'显示器',2,2,1,'2026-03-16 17:51:57','2026-03-16 17:51:57'),(9,'键盘鼠标',2,3,1,'2026-03-16 17:51:57','2026-03-16 17:51:57'),(10,'蓝牙耳机',3,1,1,'2026-03-16 17:51:57','2026-03-16 17:51:57'),(11,'音箱音响',3,2,1,'2026-03-16 17:51:57','2026-03-16 17:51:57');

/*Table structure for table `stock` */

DROP TABLE IF EXISTS `stock`;

CREATE TABLE `stock` (
                         `id` bigint NOT NULL AUTO_INCREMENT COMMENT '库存ID',
                         `product_id` bigint NOT NULL COMMENT '商品ID',
                         `stock_num` int NOT NULL DEFAULT '0' COMMENT '实际库存',
                         `seckill_stock` int DEFAULT '0' COMMENT '秒杀可用库存',
                         `VERSION` int DEFAULT '0' COMMENT '乐观锁版本号',
                         `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
                         `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                         PRIMARY KEY (`id`),
                         UNIQUE KEY `product_id` (`product_id`),
                         KEY `idx_product_id` (`product_id`)
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='库存&秒杀表';

/*Data for the table `stock` */

insert  into `stock`(`id`,`product_id`,`stock_num`,`seckill_stock`,`VERSION`,`create_time`,`update_time`) values (1,7,100,10,0,'2026-03-16 11:33:42','2026-03-16 18:46:42'),(2,8,80,10,0,'2026-03-16 11:33:42','2026-03-16 18:46:44'),(3,9,120,10,0,'2026-03-16 11:33:42','2026-03-16 18:46:45'),(4,10,500,10,0,'2026-03-16 11:33:42','2026-03-16 18:46:47'),(5,11,300,10,0,'2026-03-16 11:33:42','2026-03-16 18:46:49'),(6,12,200,10,0,'2026-03-16 11:33:42','2026-03-16 18:46:53');

/*Table structure for table `sys_admin` */

DROP TABLE IF EXISTS `sys_admin`;

CREATE TABLE `sys_admin` (
                             `id` bigint NOT NULL AUTO_INCREMENT COMMENT '管理员ID',
                             `admin_name` varchar(50) NOT NULL COMMENT '管理员账号',
                             `PASSWORD` varchar(100) NOT NULL COMMENT '密码(加密存储)',
                             `nick_name` varchar(50) DEFAULT NULL COMMENT '管理员昵称',
                             `role` tinyint DEFAULT '1' COMMENT '角色 1-普通管理员 2-超级管理员',
                             `STATUS` tinyint DEFAULT '1' COMMENT '状态 0-禁用 1-正常',
                             `last_login_time` datetime DEFAULT NULL COMMENT '最后登录时间',
                             `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                             `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                             `image` varchar(50) DEFAULT NULL COMMENT '字段说明',
                             PRIMARY KEY (`id`),
                             UNIQUE KEY `admin_name` (`admin_name`),
                             KEY `idx_admin_name` (`admin_name`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统管理员表';

/*Data for the table `sys_admin` */

insert  into `sys_admin`(`id`,`admin_name`,`PASSWORD`,`nick_name`,`role`,`STATUS`,`last_login_time`,`create_time`,`update_time`,`image`) values (1,'admin','e10adc3949ba59abbe56e057f20f883e','超级管理员',2,1,NULL,'2026-03-16 11:33:42','2026-03-16 18:17:30',NULL),(2,'operate','e10adc3949ba59abbe56e057f20f883e','运营管理员',1,1,NULL,'2026-03-16 11:33:42','2026-03-16 18:17:26',NULL);

/*Table structure for table `sys_notice` */

DROP TABLE IF EXISTS `sys_notice`;

CREATE TABLE `sys_notice` (
                              `id` bigint NOT NULL AUTO_INCREMENT COMMENT '通知ID',
                              `title` varchar(100) NOT NULL COMMENT '通知标题',
                              `content` text NOT NULL COMMENT '通知内容',
                              `notice_type` tinyint NOT NULL COMMENT '通知类型 1-系统全局通知 2-个人消息通知',
                              `user_id` bigint DEFAULT NULL COMMENT '接收用户ID（系统通知为NULL）',
                              `admin_id` bigint NOT NULL COMMENT '发布管理员ID',
                              `is_read` tinyint DEFAULT '0' COMMENT '阅读状态 0-未读 1-已读',
                              `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                              `read_time` datetime DEFAULT NULL COMMENT '阅读时间',
                              PRIMARY KEY (`id`),
                              KEY `idx_user_id` (`user_id`),
                              KEY `idx_notice_type` (`notice_type`),
                              KEY `idx_is_read` (`is_read`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统通知表（全局+个人）';

/*Data for the table `sys_notice` */

insert  into `sys_notice`(`id`,`title`,`content`,`notice_type`,`user_id`,`admin_id`,`is_read`,`create_time`,`read_time`) values (1,'秒杀活动预告','3月20日上午10点开启限时秒杀活动，敬请期待！',1,NULL,1,0,'2026-03-16 11:33:42',NULL),(2,'系统维护通知','3月18日凌晨2点-4点系统维护，届时暂停服务',1,NULL,1,0,'2026-03-16 11:33:42',NULL),(3,'订单发货提醒','您的订单 ORD202603130001 已发货',2,1,1,0,'2026-03-16 11:33:42',NULL),(4,'秒杀成功通知','恭喜您秒杀成功！请及时完成支付',2,2,1,0,'2026-03-16 11:33:42',NULL),(5,'账户安全提醒','您的账户在新设备登录，如非本人操作请修改密码',2,3,1,0,'2026-03-16 11:33:42',NULL);

/*Table structure for table `sys_user` */

DROP TABLE IF EXISTS `sys_user`;

CREATE TABLE `sys_user` (
                            `id` bigint NOT NULL AUTO_INCREMENT COMMENT '用户ID',
                            `username` varchar(50) NOT NULL COMMENT '用户名',
                            `PASSWORD` varchar(100) NOT NULL COMMENT '密码(加密存储)',
                            `phone` varchar(20) DEFAULT NULL COMMENT '手机号',
                            `STATUS` tinyint DEFAULT '1' COMMENT '状态 0-禁用 1-正常',
                            `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                            `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                            `image` varchar(50) DEFAULT NULL COMMENT '用户头像',
                            PRIMARY KEY (`id`),
                            UNIQUE KEY `username` (`username`),
                            KEY `idx_username` (`username`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统用户表';

/*Data for the table `sys_user` */

insert  into `sys_user`(`id`,`username`,`PASSWORD`,`phone`,`STATUS`,`create_time`,`update_time`,`image`) values (1,'user001','$2a$10$ZJzH4G8yN1K7s9D2a3F4e5R6t7Y8u9I0o0P9o8i7u6y5t4r3e2w1q','13800138001',1,'2026-03-16 11:33:42','2026-03-16 11:33:42',NULL),(2,'user002','$2a$10$ZJzH4G8yN1K7s9D2a3F4e5R6t7Y8u9I0o0P9o8i7u6y5t4r3e2w1q','13800138002',1,'2026-03-16 11:33:42','2026-03-16 11:33:42',NULL),(3,'user003','$2a$10$ZJzH4G8yN1K7s9D2a3F4e5R6t7Y8u9I0o0P9o8i7u6y5t4r3e2w1q','13800138003',1,'2026-03-16 11:33:42','2026-03-16 11:33:42',NULL),(4,'user004','e10adc3949ba59abbe56e057f20f883e','13369854698',1,'2026-03-16 17:08:38','2026-03-16 17:08:38',NULL);

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- sys_operation_log: 用户 & 管理员操作日志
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
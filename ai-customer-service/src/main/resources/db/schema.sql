-- ============================================================
-- 智能客服机器人 数据表 (reuse seckill_cloud)
-- 应用方式: mysql -uroot -proot seckill_cloud < schema.sql
-- ============================================================

CREATE TABLE IF NOT EXISTS ai_session (
    id              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    session_id      VARCHAR(64)  NOT NULL COMMENT '会话ID(前端每次新对话生成的uuid)',
    source          VARCHAR(32)  DEFAULT 'widget' COMMENT '来源: widget/admin/test',
    user_ref        VARCHAR(64)  DEFAULT NULL COMMENT '用户标识(手机号/用户名,可空)',
    status          VARCHAR(16)  DEFAULT 'active' COMMENT '状态: active=进行中 transferred=已转人工 closed=已关闭',
    transfer_reason VARCHAR(255) DEFAULT NULL COMMENT '转人工原因/摘要',
    create_time     DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time     DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_session_id (session_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服会话';

CREATE TABLE IF NOT EXISTS ai_message (
    id          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    session_id  VARCHAR(64) NOT NULL COMMENT '所属会话ID',
    role        VARCHAR(16) NOT NULL COMMENT '角色: user/assistant/system',
    content     TEXT        COMMENT '消息内容',
    extra       VARCHAR(512) DEFAULT NULL COMMENT '扩展(工具调用摘要等)',
    create_time DATETIME    DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_session_time (session_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服消息(对话留痕)';

CREATE TABLE IF NOT EXISTS ai_knowledge_doc (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    title       VARCHAR(200) NOT NULL COMMENT '文档标题/知识条目标题',
    source_type VARCHAR(16)  NOT NULL COMMENT '来源: manual=手工录入 seed=预置文档 product=商品同步',
    ref_id      BIGINT       DEFAULT NULL COMMENT '关联ID(source_type=product时为product_id)',
    content     LONGTEXT     COMMENT '原文(切块前的完整内容)',
    chunk_count INT          DEFAULT 0 COMMENT '切块数',
    status      VARCHAR(16)  DEFAULT 'active' COMMENT 'active/deleted',
    create_time DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_source (source_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服知识库文档源';

-- D4: 客服管理共享密钥(可轮换/可过期/可共享)。明文仅轮换时返回一次,库中只存 sha256 哈希。
CREATE TABLE IF NOT EXISTS ai_admin_key (
    id          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    key_hash    VARCHAR(64) NOT NULL COMMENT '共享密钥 sha256(hex)',
    remark      VARCHAR(255) DEFAULT NULL COMMENT '备注(用途/轮换人)',
    expire_time DATETIME     DEFAULT NULL COMMENT '过期时间, NULL=不过期',
    status      TINYINT      DEFAULT 1 COMMENT '1=有效 0=已作废(被轮换)',
    create_time DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_status_expire (status, expire_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服知识库管理密钥(轮换记录)';

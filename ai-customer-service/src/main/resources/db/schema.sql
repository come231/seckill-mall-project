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
    memory_json     VARCHAR(1024) DEFAULT NULL COMMENT '会话业务记忆(JSON: lastOrderNo/lastProductName 等,供漏参复用)',
    -- 上下文记忆:超出 token 预算被挤出窗口的旧消息,压缩成摘要留在这里。
    -- summary_upto_id 划定「原文窗口」的起点(<= 该 id 的消息已并入摘要,不再作为原文注入)。
    -- 老库由 SessionService#migrate 启动时自动补这三列,手工建库时以本文件为准。
    summary         TEXT         COMMENT '较早对话的滚动摘要(被挤出 token 窗口的旧消息压缩而来)',
    summary_upto_id BIGINT       NOT NULL DEFAULT 0 COMMENT '摘要已覆盖到的 ai_message.id(<= 该值的消息已并入摘要)',
    summary_time    DATETIME     DEFAULT NULL COMMENT '摘要最近更新时间',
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
    KEY idx_session_time (session_id, create_time),
    -- 记忆裁剪固定按「会话内 id 倒序取最近若干条」,这个索引让取最新消息免于文件排序
    KEY idx_session_msg (session_id, id)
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

-- 运行时配置(D5):模型地址/密钥/模型名/温度、RAG 召回参数、记忆窗口。
-- 后台「AI 参数配置」页改的就是这张表;未设置的项回落 application.yml / local-keys.properties。
-- 注意:llm.api-key 在此以明文存储(与 local-keys.properties 同级别),库权限需自行收紧。
-- 本表由 SettingService 启动时 CREATE TABLE IF NOT EXISTS 兜底,手工建库时以此为准。
CREATE TABLE IF NOT EXISTS ai_setting (
    setting_key   VARCHAR(64)  NOT NULL COMMENT '配置键,如 llm.model / rag.top-k',
    setting_value VARCHAR(512) DEFAULT NULL COMMENT '配置值(文本)',
    remark        VARCHAR(255) DEFAULT NULL COMMENT '备注',
    update_time   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (setting_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服运行时配置(模型/RAG/记忆)';

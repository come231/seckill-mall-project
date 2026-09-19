package com.example.robot.service;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 运行时配置存储(ai_setting 表)。给「后台改配置、免重启生效」用的那一层。
 *
 * <p>为什么要有它:模型地址/密钥、RAG 召回参数、记忆窗口原本都写死在
 * application.yml,改一次得改文件 + 重启。落库之后后台页面能直接改,改完当轮生效。</p>
 *
 * <p>约定:</p>
 * <ul>
 *   <li>值是 VARCHAR 文本;空串/纯空白视为「未设置」,由调用方回落 yml 默认值;</li>
 *   <li>全量读进内存缓存(配置就几十条,读多写少),写库成功才更新缓存;</li>
 *   <li>建表用 CREATE TABLE IF NOT EXISTS,首次启动即可用,不必手工跑 SQL
 *       (schema.sql 里同样有一份,保证新环境建库时有完整结构)。</li>
 * </ul>
 */
@Service
public class SettingService {

    private static final Logger log = LoggerFactory.getLogger(SettingService.class);

    private static final String DDL = """
            CREATE TABLE IF NOT EXISTS ai_setting (
                setting_key   VARCHAR(64)  NOT NULL COMMENT '配置键',
                setting_value VARCHAR(512) DEFAULT NULL COMMENT '配置值(文本)',
                remark        VARCHAR(255) DEFAULT NULL COMMENT '备注',
                update_time   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                PRIMARY KEY (setting_key)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服运行时配置(模型/RAG/记忆)'""";

    private final JdbcTemplate jdbc;
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public SettingService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostConstruct
    void init() {
        try {
            jdbc.execute(DDL);
            reload();
            log.info("[setting] 运行时配置已加载 {} 条:{}", cache.size(), cache.keySet());
        } catch (Exception e) {
            // 配置层坏掉不该拖垮整个客服:回落 yml 默认值继续跑,启动日志里明确报出来
            log.error("[setting] 配置表初始化/加载失败,本次全部回落 application.yml 默认值: {}", e.toString(), e);
        }
    }

    private void reload() {
        cache.clear();
        jdbc.queryForList("SELECT setting_key, setting_value FROM ai_setting")
                .forEach(row -> {
                    Object k = row.get("setting_key");
                    Object v = row.get("setting_value");
                    if (k != null && v != null && !String.valueOf(v).isBlank()) {
                        cache.put(String.valueOf(k), String.valueOf(v).trim());
                    }
                });
    }

    /** 原始值;未设置返回 null。 */
    public String get(String key) {
        return cache.get(key);
    }

    public String get(String key, String def) {
        String v = cache.get(key);
        return v == null ? def : v;
    }

    public int getInt(String key, int def) {
        String v = cache.get(key);
        if (v == null) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            log.warn("[setting] {} 的值 {} 不是整数,回落默认 {}", key, v, def);
            return def;
        }
    }

    public double getDouble(String key, double def) {
        String v = cache.get(key);
        if (v == null) {
            return def;
        }
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            log.warn("[setting] {} 的值 {} 不是数字,回落默认 {}", key, v, def);
            return def;
        }
    }

    public boolean getBool(String key, boolean def) {
        String v = cache.get(key);
        return v == null ? def : Boolean.parseBoolean(v.trim());
    }

    /**
     * 写入(upsert)。value 为 null/空白时删除该键(= 恢复 yml 默认)。
     */
    public void set(String key, String value, String remark) {
        String v = value == null ? null : value.trim();
        if (v == null || v.isEmpty()) {
            jdbc.update("DELETE FROM ai_setting WHERE setting_key = ?", key);
            cache.remove(key);
            log.info("[setting] {} 已清除,恢复默认值", key);
            return;
        }
        jdbc.update("INSERT INTO ai_setting (setting_key, setting_value, remark) VALUES (?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), remark = VALUES(remark)", key, v, remark);
        cache.put(key, v);
        log.info("[setting] {} 已更新", key);
    }

    /** 全部已设置项(不含默认值)。 */
    public Map<String, String> all() {
        return new LinkedHashMap<>(cache);
    }

    /** 是否显式设置过某项。 */
    public boolean isSet(String key) {
        return cache.containsKey(key);
    }
}

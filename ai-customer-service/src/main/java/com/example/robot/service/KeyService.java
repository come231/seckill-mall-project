package com.example.robot.service;

import com.example.robot.config.RobotProperties;
import com.example.robot.config.RuntimeConfig;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 客服知识库管理密钥(D4):超级管理员引导密钥(robot.master-key,仅超管持有,不入库/不入仓)
 * 用于轮换"共享管理密钥";共享钥可设过期、可被多个管理员持有使用。库中只存 sha256,明文仅轮换时返回一次。
 *
 * <p>校验规则:知识接口接受 {@code X-Admin-Key} = 引导密钥(超管直用) 或 任一未过期的有效共享钥。</p>
 */
@Service
public class KeyService {

    private static final int RAW_LEN = 32; // 生成的共享钥为 32 位十六进制
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final RobotProperties props;

    public KeyService(JdbcTemplate jdbc, RobotProperties props) {
        this.jdbc = jdbc;
        this.props = props;
    }

    /** sha256(hex)。 */
    public static String sha256(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /** 是否为引导密钥(超级管理员身份)。 */
    public boolean isMaster(String raw) {
        String master = props.getMasterKey();
        return master != null && !master.isBlank() && Objects.equals(master.trim(), raw == null ? null : raw.trim());
    }

    /** 是否被允许:引导密钥 或 命中未过期的有效共享钥。 */
    public boolean isAllowed(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        if (isMaster(raw)) {
            return true;
        }
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_admin_key WHERE key_hash = ? AND status = 1 "
                        + "AND (expire_time IS NULL OR expire_time > NOW())",
                Integer.class, sha256(raw.trim()));
        return n != null && n > 0;
    }

    /**
     * 该明文钥是否命中过库里的历史记录(即:确实签发过,但现在已作废或已过期)。
     * 只用于把 401 的提示说清楚,不参与鉴权判定。
     */
    public boolean isRevokedOrExpired(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_admin_key WHERE key_hash = ?", Integer.class, sha256(raw.trim()));
        return n != null && n > 0;
    }

    /**
     * 可对外的密钥配置摘要(不含任何明文密钥)。
     * 供后台在"要不要输引导密钥"这件事上给出明确指引——原来只能靠猜。
     */
    public Map<String, Object> publicConfig() {
        boolean configured = props.getMasterKey() != null && !props.getMasterKey().isBlank();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("masterKeyConfigured", configured);
        // 打码提示:让管理员能认出自己手上那把是不是引导密钥,又不至于把明文暴露在接口里
        out.put("masterKeyHint", configured ? RuntimeConfig.mask(props.getMasterKey()) : null);
        out.put("masterKeySource", "local-keys.properties → robot.master-key");
        out.put("keyDefaultExpireHours", props.getKeyDefaultExpireHours());
        return out;
    }

    /**
     * 轮换:作废所有有效共享钥 → 生成新钥。
     * 调用方需已通过 isMaster 鉴权。
     *
     * @param expireHours 有效期小时;0 = 不过期;null = 用配置默认
     */
    public Rotated rotate(Integer expireHours, String remark) {
        int eff = (expireHours == null) ? props.getKeyDefaultExpireHours() : expireHours;
        LocalDateTime expire = null;
        if (eff > 0) {
            expire = LocalDateTime.now().plusHours(eff);
        }
        jdbc.update("UPDATE ai_admin_key SET status = 0 WHERE status = 1");
        String raw = randomHex(RAW_LEN);
        jdbc.update("INSERT INTO ai_admin_key (key_hash, remark, expire_time, status) VALUES (?, ?, ?, 1)",
                sha256(raw), remark == null || remark.isBlank() ? null : remark.trim(), expire);
        return new Rotated(raw, expire);
    }

    /** 当前有效共享钥摘要(不含明文,供超管查看有效期)。 */
    public Map<String, Object> activeSummary() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, remark, expire_time AS expireTime, create_time AS createTime "
                        + "FROM ai_admin_key WHERE status = 1 ORDER BY id DESC");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("masterKeyConfigured", props.getMasterKey() != null && !props.getMasterKey().isBlank());
        out.put("activeKeys", rows);
        out.put("count", rows.size());
        return out;
    }

    private static String randomHex(int lenBytes) {
        byte[] b = new byte[lenBytes / 2];
        RANDOM.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    /** 轮换结果:明文钥(仅此一次返回)+ 过期时间(null=不过期)。 */
    public record Rotated(String adminKey, LocalDateTime expireTime) {
    }
}

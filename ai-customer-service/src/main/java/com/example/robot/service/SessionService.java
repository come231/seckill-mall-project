package com.example.robot.service;

import com.example.robot.config.RuntimeConfig;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 会话与消息(D3):
 * <ul>
 *   <li>ai_session:一个 sessionId 一行,状态 active → transferred(转人工)/closed</li>
 *   <li>ai_message:每轮 user/assistant 各一行,落库供「历史仍在/可复盘」,也作为重启后恢复上下文的来源</li>
 * </ul>
 *
 * <p><b>上下文记忆(按 token 预算,不再是固定 N 条截断)</b>:{@link #loadContext} 先取会话摘要,
 * 再从<b>最新消息往前</b>逐条累加 token,达到预算即停——优先保留最新对话。被挤出窗口的旧消息
 * 由 {@link SummaryService} 压缩回 ai_session.summary,所以「记得住」和「不超预算」不再互斥。</p>
 *
 * <p>摘要三件套落在 ai_session 上:summary(正文)、summary_upto_id(已并入摘要的最大消息 id,
 * 用来划定「原文窗口」的起点)、summary_time(最近一次压缩时间)。老库没有这三列,
 * 启动时 {@link #migrate()} 按列存在性补齐,不必手工跑 SQL。</p>
 */
@Service
public class SessionService {

    private static final Logger log = LoggerFactory.getLogger(SessionService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 单次拉取原始消息的<b>安全阀</b>(不是截断手段):正常对话远到不了这个量,只有「用户连发几百条
     * 『嗯/好的』」这类极短消息才可能让 token 预算单独失效。定成常量而非配置项,是因为它一旦被调小
     * 就会盖掉 token 预算、把记忆悄悄变回「固定 N 条」——旧库里的 memory.window=8 正是这么来的。
     */
    private static final int MAX_WINDOW_MESSAGES = 200;

    private final JdbcTemplate jdbc;
    private final RuntimeConfig runtimeConfig;
    private final TokenCounter tokenCounter;

    public SessionService(JdbcTemplate jdbc, RuntimeConfig runtimeConfig, TokenCounter tokenCounter) {
        this.jdbc = jdbc;
        this.runtimeConfig = runtimeConfig;
        this.tokenCounter = tokenCounter;
    }

    // ---------------- 建表补列 ----------------

    /** 老库补列/补索引(幂等)。DDL 失败只告警:记忆降级为「只有近期原文」,对话本身不受影响。 */
    @PostConstruct
    void migrate() {
        try {
            addColumnIfMissing("ai_session", "summary",
                    "ALTER TABLE ai_session ADD COLUMN summary TEXT COMMENT '较早对话的滚动摘要(被挤出 token 窗口的旧消息压缩而来)'");
            addColumnIfMissing("ai_session", "summary_upto_id",
                    "ALTER TABLE ai_session ADD COLUMN summary_upto_id BIGINT NOT NULL DEFAULT 0 "
                            + "COMMENT '摘要已覆盖到的 ai_message.id(<= 该值的消息已并入摘要)'");
            addColumnIfMissing("ai_session", "summary_time",
                    "ALTER TABLE ai_session ADD COLUMN summary_time DATETIME DEFAULT NULL COMMENT '摘要最近更新时间'");
            addIndexIfMissing("ai_message", "idx_session_msg",
                    "ALTER TABLE ai_message ADD INDEX idx_session_msg (session_id, id)");
        } catch (Exception e) {
            log.warn("[session] 会话表结构补齐失败(记忆将只保留近期原文): {}", e.toString(), e);
        }
    }

    private void addColumnIfMissing(String table, String column, String ddl) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                Integer.class, table, column);
        if (n == null || n == 0) {
            jdbc.execute(ddl);
            log.info("[session] 已补齐列 {}.{}", table, column);
        }
    }

    private void addIndexIfMissing(String table, String index, String ddl) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?",
                Integer.class, table, index);
        if (n == null || n == 0) {
            // 索引是「按 id 倒序取最近消息」的效率保障;加索引失败(如权限不足)不影响正确性
            try {
                jdbc.execute(ddl);
                log.info("[session] 已补齐索引 {}.{}", table, index);
            } catch (Exception e) {
                log.warn("[session] 索引 {}.{} 创建失败,取历史消息将走文件排序: {}", table, index, e.toString());
            }
        }
    }

    // ---------------- 会话 ----------------

    /** 取回/建立会话(不存在则插入 status=active)。 */
    public void ensureSession(String sessionId, String source) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_session WHERE session_id = ?", Integer.class, sessionId);
        if (n == null || n == 0) {
            jdbc.update("INSERT INTO ai_session(session_id, source, status) VALUES (?, ?, 'active')",
                    sessionId, source == null || source.isBlank() ? "widget" : source);
        }
    }

    /** 追加一条消息到 ai_message。 */
    public void saveMessage(String sessionId, String role, String content) {
        jdbc.update("INSERT INTO ai_message(session_id, role, content) VALUES (?, ?, ?)",
                sessionId, role, content);
    }

    // ---------------- 上下文记忆:摘要 + 按 token 预算裁剪的近期原文 ----------------

    /**
     * 组装本轮要注入模型的记忆上下文:会话摘要 + 近期原始消息。
     *
     * <p>裁剪规则(<b>从最新往前累加,到预算即停</b>):</p>
     * <ol>
     *   <li>摘要先按 summary-tokens 上限裁一次(超了按 token 边界留尾部),它占掉的那部分预算要扣掉;</li>
     *   <li>从最新的消息开始往前累加 (正文 token + {@link TokenCounter#PER_MESSAGE_OVERHEAD}),
     *       放不下就停——所以任何时刻「留下的一定是最新的那几轮」。</li>
     * </ol>
     * 条数上限({@link #MAX_WINDOW_MESSAGES})只作安全阀,不参与「该留几条」的决策。
     * 数据库/配置异常一律降级为空上下文:记忆坏掉不该让用户没法提问。
     */
    public Context loadContext(String sessionId) {
        RuntimeConfig.MemoryPolicy policy = runtimeConfig.memoryPolicy();
        String summary = "";
        long summaryUptoId = 0L;
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT summary, summary_upto_id FROM ai_session WHERE session_id = ?", sessionId);
            if (!rows.isEmpty()) {
                Object s = rows.get(0).get("summary");
                summary = s == null ? "" : String.valueOf(s).trim();
                summaryUptoId = asLong(rows.get(0).get("summary_upto_id"));
            }
        } catch (Exception e) {
            log.warn("[session] 读取会话摘要失败,本轮按无摘要处理 sessionId={} : {}", sessionId, e.toString());
        }

        int budget = Math.max(0, policy.tokenBudget());
        // 注:summary-enabled 只决定「要不要继续折叠旧消息」,已存在的摘要一律照常注入——
        // 它是那批旧消息唯一的留存,关掉折叠也不该把它丢掉。
        // 摘要上限再夹一次总预算:两个配置项配反(摘要上限 > 总预算)时,预算依然是硬顶。
        if (!summary.isEmpty()) {
            summary = tokenCounter.tail(summary, Math.min(Math.max(0, policy.summaryTokens()), budget));
        }
        int summaryTokens = tokenCounter.count(summary);

        List<Map<String, Object>> rows;
        try {
            rows = jdbc.queryForList(
                    "SELECT id, role, content FROM ai_message "
                            + "WHERE session_id = ? AND id > ? ORDER BY id DESC LIMIT ?",
                    sessionId, summaryUptoId, MAX_WINDOW_MESSAGES);
        } catch (Exception e) {
            log.warn("[session] 读取历史消息失败,本轮无近期对话 sessionId={} : {}", sessionId, e.toString());
            rows = List.of();
        }

        int remaining = budget - summaryTokens;
        int messageTokens = 0;
        long newestId = 0L;
        // rows 已是「最新 → 最旧」,正是要累加的方向
        List<Msg> kept = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> r = rows.get(i);
            long id = asLong(r.get("id"));
            if (i == 0) {
                newestId = id;
            }
            String content = r.get("content") == null ? "" : String.valueOf(r.get("content"));
            int cost = tokenCounter.count(content) + TokenCounter.PER_MESSAGE_OVERHEAD;
            if (messageTokens + cost > remaining) {
                // 到预算上限,停止累加——剩下的更旧,直接丢弃(交给摘要折叠)
                break;
            }
            messageTokens += cost;
            kept.add(new Msg(id, String.valueOf(r.get("role")), content));
        }
        Collections.reverse(kept);

        int keptTokens = summaryTokens + messageTokens;
        int dropped = rows.size() - kept.size();
        long windowFromId = kept.isEmpty() ? 0L : kept.get(0).id();
        if (dropped > 0) {
            log.info("[chat] 记忆裁剪 sessionId={} 预算={} 摘要={}t 原文={}条/{}t 丢弃={}条(最旧保留 id={})",
                    sessionId, budget, summaryTokens, kept.size(), messageTokens, dropped, windowFromId);
        }
        return new Context(summary, kept, summaryTokens, messageTokens, keptTokens, budget,
                dropped, windowFromId, newestId);
    }

    /** 读取当前摘要与已覆盖到的消息 id(供折叠判断)。 */
    public SummaryState summaryState(String sessionId) {
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT summary, summary_upto_id FROM ai_session WHERE session_id = ?", sessionId);
            if (rows.isEmpty()) {
                return new SummaryState("", 0L);
            }
            Object s = rows.get(0).get("summary");
            return new SummaryState(s == null ? "" : String.valueOf(s).trim(),
                    asLong(rows.get(0).get("summary_upto_id")));
        } catch (Exception e) {
            log.warn("[session] 读取摘要状态失败 sessionId={} : {}", sessionId, e.toString());
            return new SummaryState("", 0L);
        }
    }

    /**
     * 写入新摘要。条件是 <code>summary_upto_id &lt; uptoId</code>:只允许往前推进,
     * 两个折叠任务撞上时后到的那个静默丢弃,不会用旧内容覆盖新内容。返回是否真的写入。
     */
    public boolean updateSummary(String sessionId, String summary, long uptoId) {
        int n = jdbc.update(
                "UPDATE ai_session SET summary = ?, summary_upto_id = ?, summary_time = NOW() "
                        + "WHERE session_id = ? AND summary_upto_id < ?",
                summary, uptoId, sessionId, uptoId);
        return n > 0;
    }

    /** 取某段消息(摘要待覆盖区间),按时间正序,供折叠压缩。 */
    public List<Msg> messagesBetween(String sessionId, long afterId, long beforeId, int limit) {
        return jdbc.query(
                "SELECT id, role, content FROM ai_message "
                        + "WHERE session_id = ? AND id > ? AND id < ? ORDER BY id LIMIT ?",
                (rs, i) -> new Msg(rs.getLong("id"), rs.getString("role"),
                        rs.getString("content") == null ? "" : rs.getString("content")),
                sessionId, afterId, beforeId, limit);
    }

    private static long asLong(Object v) {
        return v instanceof Number n ? n.longValue() : 0L;
    }

    // ---------------- 转人工 / 会话信息 / 留痕 ----------------

    /** 标记会话转人工;已转则仅保留首次 reason。 */
    public void markTransferred(String sessionId, String reason) {
        ensureSession(sessionId, "widget");
        if (reason == null || reason.isBlank()) {
            reason = "用户要求转人工";
        }
        jdbc.update("UPDATE ai_session SET status = 'transferred', transfer_reason = ? "
                        + "WHERE session_id = ? AND status <> 'transferred'",
                reason, sessionId);
    }

    /** 会话状态信息(供前端/验收查看)。 */
    public Map<String, Object> sessionInfo(String sessionId) {
        ensureSession(sessionId, "widget");
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT session_id AS sessionId, source, status, transfer_reason AS transferReason, "
                        + "summary_time AS summaryTime, summary_upto_id AS summaryUptoId, "
                        + "CHAR_LENGTH(COALESCE(summary, '')) AS summaryChars "
                        + "FROM ai_session WHERE session_id = ?", sessionId);
        Map<String, Object> info = list.isEmpty() ? null : list.get(0);
        Integer msgCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_message WHERE session_id = ?", Integer.class, sessionId);
        if (info != null) {
            info.put("messageCount", msgCount);
        }
        return info;
    }

    /** 会话消息留痕(供前端历史/复盘查看);limit<=0 表示不限制。 */
    public List<Map<String, Object>> history(String sessionId, int limit) {
        String sql = "SELECT id, role, content, create_time AS createTime FROM ai_message "
                + "WHERE session_id = ? ORDER BY id";
        if (limit > 0) {
            return jdbc.queryForList(sql + " LIMIT ?", sessionId, limit);
        }
        return jdbc.queryForList(sql, sessionId);
    }

    // ---------------- A1: 会话业务参数记忆(ai_session.memory_json,JSON 存取) ----------------

    /** 读取会话业务记忆(lastOrderNo/lastProductName 等);无则返回空 map(可安全 put)。 */
    public Map<String, String> memory(String sessionId) {
        Map<String, String> out = new HashMap<>();
        if (sessionId == null || sessionId.isBlank()) {
            return out;
        }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT memory_json FROM ai_session WHERE session_id = ?", sessionId);
            if (!rows.isEmpty() && rows.get(0).get("memory_json") != null) {
                String json = String.valueOf(rows.get(0).get("memory_json"));
                if (!json.isBlank()) {
                    Map<String, String> parsed = MAPPER.readValue(json, new TypeReference<Map<String, String>>() {});
                    if (parsed != null) {
                        out.putAll(parsed);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[session] 读取会话记忆失败 sessionId={} : {}", sessionId, e.toString());
        }
        return out;
    }

    /** 写入一条会话业务记忆(合并式,幂等);持久化为 JSON,失败仅告警不阻断对话。 */
    public void remember(String sessionId, String key, String value) {
        if (sessionId == null || sessionId.isBlank() || key == null || value == null) {
            return;
        }
        try {
            ensureSession(sessionId, "widget");
            Map<String, String> m = memory(sessionId);
            m.put(key, value);
            jdbc.update("UPDATE ai_session SET memory_json = ? WHERE session_id = ?",
                    MAPPER.writeValueAsString(m), sessionId);
        } catch (Exception e) {
            log.warn("[session] 写入会话记忆失败 sessionId={} key={} : {}", sessionId, key, e.toString());
        }
    }

    public record Msg(long id, String role, String content) {
    }

    /** 摘要现状:正文 + 已覆盖到的最大消息 id。 */
    public record SummaryState(String summary, long uptoId) {
    }

    /**
     * 一轮对话的记忆上下文。
     *
     * @param summary       会话摘要(已按摘要预算裁过)
     * @param messages      保留下来的近期原文,按时间正序
     * @param summaryTokens 摘要 token 数
     * @param messageTokens 原文 token 数
     * @param usedTokens    合计 token(摘要 + 原文)
     * @param budget        本轮预算
     * @param dropped       因超预算被丢弃的原文条数(已按条数上限截取,是「至少这么多」)
     * @param windowFromId  保留的原文里最旧的一条 id;0 表示一条都没留下
     * @param newestId      取到的消息里最新的一条 id;0 表示没有消息
     */
    public record Context(String summary, List<Msg> messages, int summaryTokens, int messageTokens,
                          int usedTokens, int budget, int dropped, long windowFromId, long newestId) {

        public boolean hasSummary() {
            return summary != null && !summary.isBlank();
        }

        public boolean isEmpty() {
            return !hasSummary() && (messages == null || messages.isEmpty());
        }
    }
}

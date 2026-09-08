package com.example.robot.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 会话与消息(D3):
 * <ul>
 *   <li>ai_session:一个 sessionId 一行,状态 active → transferred(转人工)/closed</li>
 *   <li>ai_message:每轮 user/assistant 各一行,落库供「历史仍在/可复盘」,也作为重启后恢复上下文的来源</li>
 * </ul>
 * 窗口记忆:读取时只取最近 N 条,控制 token。
 */
@Service
public class SessionService {

    private final JdbcTemplate jdbc;

    public SessionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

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

    /** 读取最近 limit 条(按时间正序返回,便于注入 prompt)。 */
    public List<Msg> recent(String sessionId, int limit) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT role, content FROM ai_message WHERE session_id = ? ORDER BY id DESC LIMIT ?",
                sessionId, limit);
        List<Msg> out = new ArrayList<>(rows.size());
        for (int i = rows.size() - 1; i >= 0; i--) {
            Map<String, Object> r = rows.get(i);
            out.add(new Msg(String.valueOf(r.get("role")), r.get("content") == null ? "" : String.valueOf(r.get("content"))));
        }
        return out;
    }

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
                "SELECT session_id AS sessionId, source, status, transfer_reason AS transferReason, create_time AS createTime "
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

    public record Msg(String role, String content) {
    }
}

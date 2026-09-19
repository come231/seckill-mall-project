package com.example.robot.tool;

import com.example.robot.service.SessionContext;
import org.springframework.ai.chat.model.ToolContext;

/**
 * 工具公共小工具:从 {@link ToolContext}(D4 流式,经 toolContext 注入)或 {@link SessionContext}
 * (线程本地,阻塞路径兜底)解析当前 sessionId / userId。各业务工具共用,取法保持一致。
 *
 * <p><b>身份为什么必须走这里</b>:客服要查「本账户订单」,userId 绝不能作为 @ToolParam 暴露给模型——
 * 那样模型(以及诱导它的用户)就能指定查谁的订单。身份只从请求上下文取,越权在结构上不可能发生。</p>
 */
final class ToolSupport {

    private ToolSupport() {
    }

    static String sessionId(ToolContext toolContext, SessionContext sessionContext) {
        Object sid = contextValue(toolContext, "sessionId");
        if (sid != null && !String.valueOf(sid).isBlank()) {
            return String.valueOf(sid);
        }
        String fallback = sessionContext.current();
        return (fallback == null || fallback.isBlank()) ? null : fallback;
    }

    /**
     * 当前登录用户 id;未登录返回 null。
     *
     * <p>没有「这个会话之前是谁」的兜底:sessionId 存在浏览器 localStorage、退出登录不清,
     * 用历史身份兜底会让「A 退出后 B 在同一浏览器打开客服」直接读到 A 的订单。
     * 每轮都以本轮验签结果为准。</p>
     */
    static Long userId(ToolContext toolContext, SessionContext sessionContext) {
        Object v = contextValue(toolContext, "userId");
        Long id = toLong(v);
        return id != null ? id : sessionContext.userId();
    }

    /** 从 ToolContext 取一个值;不存在/为空返回 null(注入方不会放 null 值,见 RobotChatController)。 */
    private static Object contextValue(ToolContext toolContext, String key) {
        if (toolContext == null || toolContext.getContext() == null) {
            return null;
        }
        return toolContext.getContext().get(key);
    }

    /** ToolContext 里可能是 Number,也可能是字符串(会话记忆读回来是 String),两种都认。 */
    private static Long toLong(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

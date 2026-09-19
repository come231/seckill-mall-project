package com.example.robot.service;

import org.springframework.stereotype.Component;

/**
 * 请求级"当前会话 / 当前用户"传递:@Tool 方法没有 Request 上下文,故在进入对话处理前把
 * sessionId 与 userId 放入线程本地;工具读取它去标记会话、或查「本账户订单」。
 *
 * <p><b>注意这只是阻塞路径的兜底通道</b>:SSE 流式接口里的工具跑在 Reactor/Feign 线程上,
 * 拿不到请求线程的 ThreadLocal,那条路径必须靠 ToolContext 传递(见 {@link com.example.robot.tool.ToolSupport})。</p>
 */
@Component
public class SessionContext {

    private final ThreadLocal<String> current = new ThreadLocal<>();

    private final ThreadLocal<Long> currentUserId = new ThreadLocal<>();

    /** 进入对话处理前设置;userId 可为 null(未登录)。 */
    public void set(String sessionId, Long userId) {
        current.set(sessionId);
        currentUserId.set(userId);
    }

    /** 当前会话 id;无则空字符串(工具侧兜底,正常不会发生)。 */
    public String current() {
        String v = current.get();
        return v == null ? "" : v;
    }

    /** 当前登录用户 id;未登录为 null。 */
    public Long userId() {
        return currentUserId.get();
    }

    /** 请求结束必须调用:Tomcat 线程是复用的,漏清会把上一个用户的身份带进下一个请求。 */
    public void clear() {
        current.remove();
        currentUserId.remove();
    }
}

package com.example.robot.service;

import org.springframework.stereotype.Component;

/**
 * 请求级"当前会话"传递:@Tool 方法没有 Request 上下文,故在进入对话处理前把 sessionId
 * 放入线程本地;工具(如 transferToHuman)读取它去标记对应会话。同线程同步调用结束后清除。
 */
@Component
public class SessionContext {

    private final ThreadLocal<String> current = new ThreadLocal<>();

    public void set(String sessionId) {
        current.set(sessionId);
    }

    /** 当前会话 id;无则空字符串(工具侧兜底,正常不会发生)。 */
    public String current() {
        String v = current.get();
        return v == null ? "" : v;
    }

    public void clear() {
        current.remove();
    }
}

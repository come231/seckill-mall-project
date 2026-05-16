package com.seckill.common.util;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import javax.servlet.http.HttpServletRequest;

/**
 * 获取请求相关信息
 * IP、请求对象
 */
public class ServletUtil {

    // 获取当前请求
    public static HttpServletRequest getRequest() {
        return ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
    }

    // 获取客户端IP
    public static String getIp() {
        HttpServletRequest request = getRequest();
        return request.getRemoteAddr();
    }
}
package com.seckill.gateway.exception;

/**
 * 网关限流友好异常：由网关全局异常处理器转换为统一 JSON 响应。
 */
public class RateLimitFriendlyException extends RuntimeException {

    public RateLimitFriendlyException(String message) {
        super(message);
    }
}

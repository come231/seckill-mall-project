package com.seckill.common.exception;

import lombok.Data;

/**
 * 业务异常
 * 自定义抛出，全局捕获
 */
@Data
public class ServiceException extends RuntimeException {
    private int code;
    private String msg;

    public ServiceException(String msg) {
        super(msg);
        this.code = 500;
        this.msg = msg;
    }
}
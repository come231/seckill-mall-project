package com.seckill.common.core;

import java.io.Serializable;
import lombok.Data;

/** 全局统一返回结果（含 Dubbo RPC 序列化） */
@Data
public class Result<T> implements Serializable {
    private static final long serialVersionUID = 1L;
    // 响应码：200成功，500失败
    private int code;
    // 响应消息
    private String msg;
    // 响应数据
    private T data;

    // 成功返回
    public static <T> Result<T> success(T data) {
        Result<T> result = new Result<>();
        result.setCode(200);
        result.setMsg("操作成功");
        result.setData(data);
        return result;
    }

    // 失败返回
    public static <T> Result<T> error(String msg) {
        Result<T> result = new Result<>();
        result.setCode(500);
        result.setMsg(msg);
        result.setData(null);
        return result;
    }
}

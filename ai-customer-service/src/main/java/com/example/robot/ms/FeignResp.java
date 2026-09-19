package com.example.robot.ms;

/**
 * 对齐商城微服务 com.seckill.common.core.Result 的响应外壳 {code,msg,data}。
 * Feign 反序列化用;code==200 视为业务成功(data 可能仍为 null,如订单不存在)。
 */
public record FeignResp<T>(Integer code, String msg, T data) {

    public boolean ok() {
        return code != null && code == 200;
    }
}

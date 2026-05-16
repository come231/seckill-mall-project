package com.seckill.gateway.handler;

import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.BlockRequestHandler;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.authority.AuthorityException;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowException;
import com.alibaba.csp.sentinel.slots.block.flow.param.ParamFlowException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;

/** Sentinel 网关流控 / 熔断 / 授权等触发时的统一 JSON 响应（在 {@link com.community.gateway.config.SentinelGatewayConfig} 中注册）。 */
@Slf4j
@Component
public class GatewayBlockHandler implements BlockRequestHandler {

    @Override
    public Mono<ServerResponse> handleRequest(ServerWebExchange exchange, Throwable ex) {
        Map<String, Object> result = new HashMap<>();
        result.put("code", 429);
        result.put("data", null);

        if (ex instanceof DegradeException) {
            log.warn("触发熔断降级: {}", exchange.getRequest().getURI());
            result.put("msg", "系统降级保护中，请稍后再试");
        } else if (ex instanceof ParamFlowException) {
            log.warn("触发热点参数限流: {}", exchange.getRequest().getURI());
            result.put("msg", "请求过于频繁，请稍后再试");
        } else if (ex instanceof FlowException) {
            log.warn("触发流控限流: {}", exchange.getRequest().getURI());
            result.put("msg", "请求过于频繁，请稍后再试");
        } else if (ex instanceof AuthorityException) {
            log.warn("触发授权规则: {}", exchange.getRequest().getURI());
            result.put("msg", "没有权限");
        } else if (ex instanceof BlockException) {
            log.warn("触发 Sentinel 规则: {}", exchange.getRequest().getURI());
            result.put("msg", "系统繁忙，请稍后再试");
        } else {
            log.error("网关 Sentinel 回调未知异常: {}", ex.getMessage(), ex);
            result.put("msg", "系统繁忙，请稍后再试");
        }

        return ServerResponse.status(HttpStatus.TOO_MANY_REQUESTS)
            .contentType(MediaType.APPLICATION_JSON)
            .body(BodyInserters.fromValue(result));
    }
}

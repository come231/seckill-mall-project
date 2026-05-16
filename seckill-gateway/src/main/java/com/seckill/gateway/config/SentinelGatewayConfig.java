package com.seckill.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;

import com.seckill.gateway.handler.GatewayBlockHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;

import javax.annotation.PostConstruct;

/**
 * 注册 Sentinel Spring Cloud Gateway 限流/熔断等触发时的响应体。
 * <p>
 * 网关流控过滤器由 {@code spring-cloud-alibaba-sentinel-gateway} 自动装配；
 * 流控规则在 Sentinel 控制台「网关」菜单中配置（资源名一般为路由 {@code id}，与 {@code spring.cloud.gateway.routes} 一致）。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class SentinelGatewayConfig {

    private final GatewayBlockHandler gatewayBlockHandler;

    @PostConstruct
    public void initBlockHandler() {
        GatewayCallbackManager.setBlockHandler(gatewayBlockHandler);
        log.info("Sentinel Gateway BlockRequestHandler 已注册");
    }
}

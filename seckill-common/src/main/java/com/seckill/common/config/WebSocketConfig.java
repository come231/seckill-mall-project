package com.seckill.common.config;

import org.springframework.boot.actuate.endpoint.web.annotation.ServletEndpoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.server.standard.ServerEndpointExporter;

/**
 * @author 杨
 * @version 1.0
 * @date 2026/5/14 13:39
 * @description TODO: WebSocketConfig用于实现WebSocket长连接通信
 */
@Configuration
public class WebSocketConfig {

    @Bean
    public ServerEndpointExporter serverEndpointExported(){
        return new ServerEndpointExporter();
    }
}

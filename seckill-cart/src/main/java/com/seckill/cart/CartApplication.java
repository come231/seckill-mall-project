package com.seckill.cart;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;

/**
 * 购物车服务启动类
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/26
 * @description TODO: 购物车服务启动类
 */
@SpringBootApplication(scanBasePackages = {"com.seckill"})
@EnableDiscoveryClient
@MapperScan("com.seckill.cart.mapper")
@EnableDubbo
public class CartApplication {
    public static void main(String[] args) {
        SpringApplication.run(CartApplication.class, args);
    }
}

package com.seckill.order;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@MapperScan("com.seckill.order.mapper")
@EnableDubbo
@EnableScheduling
@EnableAsync // 开启异步 + 线程池
// ✅ 必须加这一行，扫描 common 包
@ComponentScan(basePackages = {
    "com.seckill" // 👈 关键！让 Spring 找到自动填充器
})
public class OrderApplication {
    public static void main(String[] args) {
        SpringApplication.run(OrderApplication.class, args);
    }
}





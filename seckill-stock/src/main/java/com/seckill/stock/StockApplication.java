package com.seckill.stock;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@SpringBootApplication
@MapperScan("com.seckill.stock.mapper")
@EnableDubbo
@EnableTransactionManagement // 开启事务
@EnableAsync // 开启异步 + 线程池
@EnableScheduling // <-- 加这个
// ✅ 必须加这一行，扫描 common 包
@ComponentScan(basePackages = {
    "com.seckill" // 👈 关键！让 Spring 找到自动填充器
})
public class StockApplication {
    public static void main(String[] args) {
        SpringApplication.run(StockApplication.class, args);
    }
}

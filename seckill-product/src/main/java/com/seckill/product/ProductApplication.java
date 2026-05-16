package com.seckill.product;

import org.springframework.boot.SpringApplication;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

@SpringBootApplication
@EnableDubbo
// 关键：扫描 common 模块的包路径
@ComponentScan(basePackages = {
    "com.seckill.product", // 自己模块
    "com.seckill.common" // 公共模块（必须加）
})
public class ProductApplication {
    public static void main(String[] args) {
        SpringApplication.run(ProductApplication.class, args);
    }
}

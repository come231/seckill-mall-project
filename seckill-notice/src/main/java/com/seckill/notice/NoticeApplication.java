package com.seckill.notice;

import org.springframework.boot.SpringApplication;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableDubbo
@EnableScheduling
// 关键：扫描 common 模块的包路径
@ComponentScan(basePackages = {
    "com.seckill.notice", // 自己模块
    "com.seckill.common" // 公共模块（必须加）
})
public class NoticeApplication {
    public static void main(String[] args) {
        SpringApplication.run(NoticeApplication.class, args);
    }
}

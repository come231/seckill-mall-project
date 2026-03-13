package org.example.seckillgateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

@SpringBootApplication
//开启Spring Cloud的服务发现客户功能
@EnableDiscoveryClient
public class SeckillGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(SeckillGatewayApplication.class, args);
    }

}

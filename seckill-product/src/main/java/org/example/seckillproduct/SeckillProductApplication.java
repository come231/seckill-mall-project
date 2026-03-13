package org.example.seckillproduct;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

@SpringBootApplication
@EnableDiscoveryClient
public class SeckillProductApplication {

    public static void main(String[] args) {
        SpringApplication.run(SeckillProductApplication.class, args);
    }

}

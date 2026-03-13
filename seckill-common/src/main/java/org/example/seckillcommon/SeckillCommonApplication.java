package org.example.seckillcommon;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

@SpringBootApplication
@EnableDiscoveryClient
public class SeckillCommonApplication {

	public static void main(String[] args) {
		SpringApplication.run(SeckillCommonApplication.class, args);
	}

}

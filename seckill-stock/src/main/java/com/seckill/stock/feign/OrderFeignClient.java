package com.seckill.stock.feign;

import com.seckill.common.core.BaseEntity;
import com.seckill.common.core.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "seckill-order")
public interface OrderFeignClient {

    @PostMapping("/order/confirm")
    Result confirm(@RequestParam("orderId") Long orderId);

    @PostMapping("/order/delete")
    Result delete(@RequestParam("orderId") Long orderId);

    @GetMapping("/order/status")
    Result<Boolean> status(@RequestParam("orderId") Long orderId);
}
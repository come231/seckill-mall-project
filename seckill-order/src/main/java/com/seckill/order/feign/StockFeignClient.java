package com.seckill.order.feign;

import com.seckill.common.core.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "seckill-stock")
public interface StockFeignClient {


    //订单取消归还库存
    @PostMapping("/return")
    Result returnStock(@RequestParam("product_id") Long product_id,
                       @RequestParam("buy_num") int num);

}
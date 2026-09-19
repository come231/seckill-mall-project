package com.example.robot.ms;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * 商城库存服务 Feign 客户端(url 直连;演示期指向本机 8040)。
 * 服务端:seckill-stock Boot2.7;仅调用其免鉴权 internal 只读端点。
 */
@FeignClient(name = "seckill-stock", contextId = "robotStockClient",
        url = "${robot.ms.stock-url:http://127.0.0.1:8040}")
public interface StockClient {

    /**
     * 按商品ID查询库存;data=null 表示该商品没有库存行。
     */
    @GetMapping("/stock/internal/{productId}")
    FeignResp<StockDto> getStock(@PathVariable("productId") Long productId);
}

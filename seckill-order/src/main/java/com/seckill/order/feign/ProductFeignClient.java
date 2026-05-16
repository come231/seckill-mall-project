package com.seckill.order.feign;

import com.seckill.common.core.Result;
import com.seckill.common.dto.ProductDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "seckill-product")
public interface ProductFeignClient {
    @GetMapping("/product/get/{id}")
    Result<ProductDTO> getById(@PathVariable("id") Long id);
}
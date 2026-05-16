package com.seckill.product.controller;

import com.seckill.common.core.Result;
import com.seckill.product.entity.Product;
import com.seckill.product.service.ProductService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

@RestController
@RequestMapping("/product")
public class ProductController {

    @Resource
    private ProductService productService;

    @GetMapping("/get/{id}")
    public Result<Product> getById(@PathVariable("id") Long id) {
        return Result.success(productService.getById(id));
    }
}
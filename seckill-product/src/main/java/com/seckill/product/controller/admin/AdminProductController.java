package com.seckill.product.controller.admin;

import com.seckill.common.core.Result;
import com.seckill.product.entity.Product;
import com.seckill.product.service.ProductService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * 管理员商品控制器
 * 处理管理员后台商品相关请求
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 管理员商品控制器
 */
@Slf4j
@RestController
@RequestMapping("/admin/product")
public class AdminProductController {

    @Autowired
    private ProductService productService;

    /**
     * description TODO: 查询商品列表
     *
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 商品列表
     */
    @GetMapping("/list")
    public Result list(
                    @RequestParam(defaultValue = "1") Integer page,
                    @RequestParam(defaultValue = "10") Integer size) {
        return productService.adminList(page, size);
    }

    /**
     * description TODO: 查询商品详情
     *
     * @param id
     *            商品ID
     * @return 商品详情
     */
    @GetMapping("/{id}")
    public Result getById(@PathVariable Long id) {
        return productService.getByIdWithCache(id);
    }

    /**
     * description TODO: 添加商品
     *
     * @param product
     *            商品实体
     * @return 操作结果
     */
    @PostMapping("/add")
    public Result add(@RequestBody Product product) {
        return productService.add(product);
    }

    /**
     * description TODO: 更新商品
     *
     * @param product
     *            商品实体
     * @return 操作结果
     */
    @PutMapping("/update")
    public Result update(@RequestBody Product product) {
        return productService.update(product);
    }

    /**
     * 下架商品（保留数据，仅将状态置为下架）
     *
     * @param id
     *            商品ID
     * @return 操作结果
     */
    @PutMapping("/{id}/offline")
    public Result offline(@PathVariable Long id) {
        return productService.offline(id);
    }

    /**
     * 重新上架商品
     *
     * @param id
     *            商品ID
     * @return 操作结果
     */
    @PutMapping("/{id}/online")
    public Result online(@PathVariable Long id) {
        return productService.online(id);
    }

    /**
     * 物理删除商品
     *
     * @param id
     *            商品ID
     * @return 操作结果
     */
    @DeleteMapping("/{id}")
    public Result delete(@PathVariable Long id) {
        return productService.deleteProduct(id);
    }
}

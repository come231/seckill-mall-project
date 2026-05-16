package com.seckill.product.controller.user;

import com.seckill.common.core.Result;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.dto.ProductSalesDelta;
import java.util.List;
import com.seckill.product.service.ProductCategoryService;
import com.seckill.product.service.ProductService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * 用户商品控制器
 * 处理用户端商品相关请求
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 用户商品控制器
 */
@Slf4j
@RestController
@RequestMapping("/product")
public class UserProductController {

    @Autowired
    private ProductService productService;

    @Autowired
    private ProductCategoryService productCategoryService;

    /**
     * description TODO: 查询商品列表
     *
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @param categoryId
     *            分类ID（可选）
     * @return 商品列表
     */
    @GetMapping("/list")
    public Result list(
                    @RequestParam(defaultValue = "1") Integer page,
                    @RequestParam(defaultValue = "10") Integer size,
                    @RequestParam(required = false) Long categoryId) {
        if (categoryId != null) {
            return productService.listByCategory(categoryId, page, size);
        }
        return productService.list(page, size);
    }

    /**
     * description TODO: 查询商品详情
     *
     * @param id
     *            商品ID
     * @return 商品详情
     */
    @GetMapping("/{id}")
    public Result getById(@PathVariable("id") Long id) {
        return productService.getByIdWithCache(id);
    }

    /**
     * description TODO: 查询秒杀商品列表
     *
     * @return 秒杀商品列表
     */
    @GetMapping("/seckill/list")
    public Result seckillList() {
        return productService.seckillList();
    }

    /**
     * description TODO: 查询热销商品
     *
     * @param limit
     *            数量限制
     * @return 热销商品列表
     */
    @GetMapping("/top-sales")
    public Result topSales(@RequestParam(defaultValue = "5") Integer limit) {
        return productService.getTopSales(limit);
    }

    /**
     * description TODO: 查询商品分类
     *
     * @return 分类列表
     */
    @GetMapping("/categories")
    public Result categories() {
        return productCategoryService.getAllCategories();
    }

    /**
     * description TODO: Feign调用专用接口
     *
     * @param id
     *            商品ID
     * @return 商品DTO
     */
    @GetMapping("/feign/{id}")
    public Result<ProductDTO> getByIdFeign(@PathVariable("id") Long id) {
        return productService.getByIdFeign(id);
    }

    /**
     * 确认收货后累加销量（订单服务 Feign 调用，无需用户 Token）
     */
    @PostMapping("/feign/sales/apply")
    public Result applySalesDeltasForConfirmOrder(@RequestBody List<ProductSalesDelta> lines) {
        return productService.applySalesDeltasForConfirmOrder(lines);
    }
}

package com.seckill.product.controller;

import com.seckill.common.core.Result;
import com.seckill.product.service.ProductService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import java.math.BigDecimal;

/**
 * 商品内部服务控制器
 * 供客服机器人等外部服务只读调用(免鉴权 internal)
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description 商品内部只读查询
 */
@RestController
@RequestMapping("/product/internal")
public class ProductInternalController {

    @Resource
    private ProductService productService;

    /**
     * 按名称模糊搜索在售商品(最多 5 条)
     */
    @GetMapping("/search")
    public Result searchOnShelf(@RequestParam String keyword) {
        return productService.searchOnShelf(keyword);
    }

    /**
     * 在售商品全量列表(供知识库同步等)
     */
    @GetMapping("/all")
    public Result listAllOnShelf() {
        return productService.listAllOnShelf();
    }

    /**
     * 按用户需求推荐在售商品(客服机器人调用)
     * 关键词模糊匹配 商品名/品牌/描述/分类名;价格按到手价(秒杀价优先)过滤
     *
     * @param keyword
     *            需求关键词(可空)
     * @param minPrice
     *            预算下限(可空)
     * @param maxPrice
     *            预算上限(可空)
     * @param limit
     *            最多返回条数(默认 5、上限 10)
     */
    @GetMapping("/recommend")
    public Result recommend(@RequestParam(required = false) String keyword,
                            @RequestParam(required = false) BigDecimal minPrice,
                            @RequestParam(required = false) BigDecimal maxPrice,
                            @RequestParam(required = false) Integer limit) {
        return productService.recommendOnShelf(keyword, minPrice, maxPrice, limit);
    }
}

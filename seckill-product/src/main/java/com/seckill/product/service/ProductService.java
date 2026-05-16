package com.seckill.product.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.seckill.common.core.Result;
import com.seckill.common.dto.ProductSalesDelta;
import com.seckill.product.entity.Product;
import java.util.List;

/**
 * 商品服务接口
 * 定义商品相关的业务操作
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 商品业务接口
 */
public interface ProductService extends IService<Product> {

    /**
     * description TODO: 分页查询商品列表
     *
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 商品分页列表
     */
    Result list(Integer page, Integer size);

    /**
     * description TODO: 按分类查询商品
     *
     * @param categoryId
     *            分类ID
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 商品分页列表
     */
    Result listByCategory(Long categoryId, Integer page, Integer size);

    /**
     * description TODO: 获取热销商品
     *
     * @param limit
     *            数量限制
     * @return 热销商品列表
     */
    Result getTopSales(Integer limit);

    /**
     * description TODO: 带缓存查询商品详情
     *
     * @param id
     *            商品ID
     * @return 商品详情
     */
    Result getByIdWithCache(Long id);

    /**
     * description TODO: 获取秒杀商品列表
     *
     * @return 秒杀商品列表
     */
    Result seckillList();

    /**
     * description TODO: 添加商品
     *
     * @param product
     *            商品实体
     * @return 操作结果
     */
    Result add(Product product);

    /**
     * description TODO: 更新商品
     *
     * @param product
     *            商品实体
     * @return 操作结果
     */
    Result update(Product product);

    /**
     * description TODO: 下架商品
     *
     * @param id
     *            商品ID
     * @return 操作结果
     */
    Result offline(Long id);

    /**
     * description TODO: Feign调用：根据ID查询商品
     *
     * @param id
     *            商品ID
     * @return 商品DTO
     */
    Result getByIdFeign(Long id);

    /**
     * 用户确认收货后，按订单行累加商品销量，并更新热销 Zset 与商品详情缓存
     */
    Result applySalesDeltasForConfirmOrder(List<ProductSalesDelta> lines);
}

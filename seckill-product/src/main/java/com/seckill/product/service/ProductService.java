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
     * description TODO: 分页查询商品列表（C 端仅查上架商品）
     *
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 商品分页列表
     */
    Result list(Integer page, Integer size);

    /**
     * 管理员后台分页查询全部商品列表（包含上架与下架商品）
     *
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 商品分页列表
     */
    Result adminList(Integer page, Integer size);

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
     * 按名称模糊搜索在售商品(供客服机器人等内部只读调用;最多 5 条)
     *
     * @param keyword
     *            关键词(商品名)
     * @return 在售商品列表
     */
    Result searchOnShelf(String keyword);

    /**
     * 在售商品全量列表(供客服知识库商品同步等只读调用)
     *
     * @return 全部在售商品
     */
    Result listAllOnShelf();

    /**
     * 按用户需求推荐在售商品(供客服机器人只读调用)。
     * 关键词同时模糊匹配 商品名/品牌/描述/分类名;价格区间按「到手价」(秒杀价优先)过滤。
     *
     * @param keyword
     *            需求关键词(可空;空则不限关键词)
     * @param minPrice
     *            预算下限(可空)
     * @param maxPrice
     *            预算上限(可空)
     * @param limit
     *            最多返回条数(默认 5、上限 10)
     * @return 候选商品列表(按销量倒序)
     */
    Result recommendOnShelf(String keyword, java.math.BigDecimal minPrice, java.math.BigDecimal maxPrice,
                            Integer limit);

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
     * 上架商品
     *
     * @param id
     *            商品ID
     * @return 操作结果
     */
    Result online(Long id);

    /**
     * 物理删除商品（同时清理商品详情缓存与热销榜缓存）
     *
     * @param id
     *            商品ID
     * @return 操作结果
     */
    Result deleteProduct(Long id);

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

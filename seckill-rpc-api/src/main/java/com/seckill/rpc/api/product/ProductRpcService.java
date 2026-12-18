package com.seckill.rpc.api.product;

import com.seckill.common.core.Result;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.dto.ProductSalesDelta;
import java.math.BigDecimal;
import java.util.List;

/** 商品服务 Dubbo 接口（替代原 Feign） */
public interface ProductRpcService {

    Result<ProductDTO> getById(Long id);

    Result<?> applySalesDeltasForConfirmOrder(List<ProductSalesDelta> lines);

    /** 按名称模糊搜索在售商品(最多 5 条)。对应原 {@code GET /product/internal/search}。 */
    Result<List<ProductDTO>> searchOnShelf(String keyword);

    /** 在售商品全量列表(供知识库同步等)。对应原 {@code GET /product/internal/all}。 */
    Result<List<ProductDTO>> listAllOnShelf();

    /**
     * 按用户需求推荐在售商品(客服机器人调用)。
     *
     * <p>对应原 {@code GET /product/internal/recommend}。关键词模糊匹配 商品名/品牌/描述/分类名;
     * 价格按<b>到手价</b>(秒杀价优先于标价)过滤。</p>
     *
     * @param keyword  需求关键词(可空)
     * @param minPrice 预算下限(可空)
     * @param maxPrice 预算上限(可空)
     * @param limit    最多返回条数(默认 5、上限 10)
     */
    Result<List<ProductDTO>> recommendOnShelf(String keyword, BigDecimal minPrice, BigDecimal maxPrice, Integer limit);
}

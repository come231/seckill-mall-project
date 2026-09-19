package com.example.robot.ms;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.util.List;

/**
 * 商城商品服务 Feign 客户端(url 直连;演示期指向本机 8030)。
 * 服务端:seckill-product Boot2.7;仅调用其免鉴权 internal 只读端点。
 */
@FeignClient(name = "seckill-product", contextId = "robotProductClient",
        url = "${robot.ms.product-url:http://127.0.0.1:8030}")
public interface ProductClient {

    /**
     * 按名称模糊搜索在售商品(最多 5 条)。
     */
    @GetMapping("/product/internal/search")
    FeignResp<List<ProductDto>> search(@RequestParam("keyword") String keyword);

    /**
     * 在售商品全量(知识库商品同步用)。
     */
    @GetMapping("/product/internal/all")
    FeignResp<List<ProductDto>> allOnShelf();

    /**
     * 按用户需求推荐在售商品(客服推荐场景):关键词模糊匹配 商品名/品牌/描述/分类名,
     * 价格按到手价(秒杀价优先)过滤,按销量倒序。
     *
     * @param keyword  需求关键词,如「耳机」「降噪」(可空)
     * @param minPrice 预算下限(可空)
     * @param maxPrice 预算上限(可空)
     * @param limit    最多返回条数(服务端默认 5、上限 10)
     */
    @GetMapping("/product/internal/recommend")
    FeignResp<List<ProductDto>> recommend(@RequestParam(value = "keyword", required = false) String keyword,
                                          @RequestParam(value = "minPrice", required = false) BigDecimal minPrice,
                                          @RequestParam(value = "maxPrice", required = false) BigDecimal maxPrice,
                                          @RequestParam(value = "limit", required = false) Integer limit);
}

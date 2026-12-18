package com.seckill.product.rpc;

import com.seckill.common.core.Result;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.dto.ProductSalesDelta;
import com.seckill.common.util.BeanConvertUtils;
import com.seckill.product.entity.Product;
import com.seckill.product.service.ProductService;
import com.seckill.rpc.api.product.ProductRpcService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService
@RequiredArgsConstructor
public class ProductRpcServiceImpl implements ProductRpcService {

    private final ProductService productService;

    @Override
    @SuppressWarnings("unchecked")
    public Result<ProductDTO> getById(Long id) {
        return productService.getByIdFeign(id);
    }

    @Override
    public Result<?> applySalesDeltasForConfirmOrder(List<ProductSalesDelta> lines) {
        return productService.applySalesDeltasForConfirmOrder(lines);
    }

    /** {@inheritDoc} */
    @Override
    public Result<List<ProductDTO>> searchOnShelf(String keyword) {
        return toProductDTOs(productService.searchOnShelf(keyword));
    }

    /** {@inheritDoc} */
    @Override
    public Result<List<ProductDTO>> listAllOnShelf() {
        return toProductDTOs(productService.listAllOnShelf());
    }

    /** {@inheritDoc} */
    @Override
    public Result<List<ProductDTO>> recommendOnShelf(String keyword, BigDecimal minPrice,
                                                     BigDecimal maxPrice, Integer limit) {
        return toProductDTOs(productService.recommendOnShelf(keyword, minPrice, maxPrice, limit));
    }

    /**
     * 把 ProductService 返回的 {@code Result<List<Product>>}(实体!)转成 {@code Result<List<ProductDTO>>}。
     *
     * <p>⚠ <b>为什么必须真转换,不能强转</b>:{@code Product} 是数据库实体,不在共享 jar 里,
     * 消费端(AI 客服)根本没有这个类。若写成
     * {@code (List<ProductDTO>) (List<?>) raw.getData()},编译能过、泛型擦除下运行也不立刻报错,
     * 要等消费端反序列化时才炸,而报错信息指向 Dubbo 序列化(「找不到类 Product」),
     * 根因是「provider 把实体发出去了」这点极难从报错反推出来
     * ——本类 {@link #getById} 上那个 {@code @SuppressWarnings("unchecked")} 是历史写法,
     * 那里 data 本来就是 DTO 所以无害,<b>不要照着抄到下面这三个方法</b>。</p>
     *
     * <p>转换用 {@link BeanConvertUtils}(Spring {@code BeanUtils.copyProperties}):
     * {@code Product} 与 {@code ProductDTO} 的 10 个字段同名同类型,可以安全整对象拷贝;
     * {@code Product} 继承来的 createTime/updateTime 在 DTO 里没有对应属性,会被静默忽略,这是预期行为。</p>
     */
    private static Result<List<ProductDTO>> toProductDTOs(Result raw) {
        if (raw == null) {
            return Result.error("商品服务未返回结果");
        }
        if (raw.getCode() != 200) {
            return Result.error(raw.getMsg());
        }
        Object data = raw.getData();
        if (data == null) {
            return Result.success(new ArrayList<>());
        }
        // 用 instanceof 而非直接强转:上游哪天把返回结构换成分页对象/Map,
        // 这里会明确地回一句错误,而不是抛 ClassCastException 让消费端看到一句无头绪的异常。
        if (!(data instanceof List)) {
            return Result.error("商品服务返回结构异常,期望列表");
        }
        List<ProductDTO> dtos = new ArrayList<>();
        for (Object item : (List<?>) data) {
            if (item == null) {
                continue;
            }
            dtos.add(item instanceof ProductDTO
                    ? (ProductDTO) item
                    : BeanConvertUtils.convert(item, ProductDTO.class));
        }
        return Result.success(dtos);
    }
}

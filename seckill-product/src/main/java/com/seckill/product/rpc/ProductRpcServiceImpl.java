package com.seckill.product.rpc;

import com.seckill.common.core.Result;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.dto.ProductSalesDelta;
import com.seckill.product.service.ProductService;
import com.seckill.rpc.api.product.ProductRpcService;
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
}

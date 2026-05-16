package com.seckill.rpc.api.product;

import com.seckill.common.core.Result;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.dto.ProductSalesDelta;
import java.util.List;

/** 商品服务 Dubbo 接口（替代原 Feign） */
public interface ProductRpcService {

    Result<ProductDTO> getById(Long id);

    Result<?> applySalesDeltasForConfirmOrder(List<ProductSalesDelta> lines);
}

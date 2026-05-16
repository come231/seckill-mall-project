package com.seckill.rpc.api.stock;

import com.seckill.common.core.Result;

/** 库存服务 Dubbo 接口（替代原 Feign） */
public interface StockRpcService {

    Result deductStock(String orderNo, Long productId, Integer num);

    Result deductStockFromRedis(Long productId, Integer num);

    Result returnStock(Long productId, Integer num);
}

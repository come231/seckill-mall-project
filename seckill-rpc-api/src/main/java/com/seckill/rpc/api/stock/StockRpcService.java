package com.seckill.rpc.api.stock;

import com.seckill.common.core.Result;

import java.util.Map;

/** 库存服务 Dubbo 接口（替代原 Feign） */
public interface StockRpcService {
    //扣减Mysql库存
    Result deductStock(String orderNo, Long productId, Integer num);
    //预扣减Redis库存
    Result deductStockFromRedis(Long productId, Integer num);
    //归还(Redis/mysql)库存
    Result returnStock(Long productId, Integer num);
    //归还Redis库存
    Result returnRedisStock(Map<Long,Integer> products);
}

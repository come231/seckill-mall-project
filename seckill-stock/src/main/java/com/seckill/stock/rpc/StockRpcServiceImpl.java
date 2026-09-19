package com.seckill.stock.rpc;

import com.seckill.common.core.Result;
import com.seckill.stock.service.StockService;
import com.seckill.rpc.api.stock.StockRpcService;
import lombok.RequiredArgsConstructor;
import org.apache.dubbo.config.annotation.DubboService;

import java.util.Map;

@DubboService
@RequiredArgsConstructor
public class StockRpcServiceImpl implements StockRpcService {

    private final StockService stockService;

    @Override
    public Result deductStock(String orderNo, Long productId, Integer num) {
        boolean ok = stockService.deductStockWithLock(orderNo, productId, num);
        return ok ? Result.success("库存扣减成功") : Result.error("库存不足");
    }

    @Override
    public Result deductStockFromRedis(Long productId, Integer num) {
        boolean ok = stockService.deductStockFromRedis(productId, num);
        return ok ? Result.success("库存扣减成功") : Result.error("库存不足");
    }

    @Override
    public Result returnStock(Long productId, Integer num) {
        stockService.returnStock(productId, num);
        stockService.returnStockToRedis(productId, num);
        return Result.success("redis/mysql库存归还成功");
    }

    @Override
    public Result returnRedisStock(Map<Long,Integer> products) {
        for(Map.Entry<Long,Integer> product:products.entrySet()){
            stockService.returnStockToRedis(product.getKey(), product.getValue());
        }
        return Result.success("redis库存归还成功");
    }

}

package com.seckill.stock.controller;

import com.seckill.common.core.Result;
import com.seckill.stock.entity.Stock;
import com.seckill.stock.service.StockService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 库存内部服务控制器
 * 供客服机器人等外部服务只读调用(免鉴权 internal)
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description 库存内部只读查询:只回传库存字段本身,不做任何扣减/预热副作用
 */
@RestController
@RequestMapping("/stock/internal")
public class StockInternalController {

    @Autowired
    private StockService stockService;

    /**
     * 按商品ID查询库存(只读)。
     * 说明:商品表 product.num 是「销量」,库存只存在于本表,客服报库存必须走这里。
     *
     * @param productId 商品ID
     * @return {productId, stockNum, seckillStock};data=null 表示该商品还没有库存行
     */
    @GetMapping("/{productId}")
    public Result getStockByProduct(@PathVariable Long productId) {
        // 查询走 StockService.getStockByProductId,与 Dubbo 侧的 StockRpcServiceImpl 共用同一实现。
        // 原先这里自带的 lambdaQuery() 是第二份查询逻辑,两处一旦分叉会出现
        // 「HTTP 能查到、RPC 查不到」这类极难定位的差异。
        Stock stock = stockService.getStockByProductId(productId);
        if (stock == null) {
            return Result.success(null);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("productId", stock.getProductId());
        data.put("stockNum", stock.getStockNum());
        data.put("seckillStock", stock.getSeckillStock());
        return Result.success(data);
    }
}

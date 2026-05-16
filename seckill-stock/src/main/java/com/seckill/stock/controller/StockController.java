package com.seckill.stock.controller;

import com.seckill.common.core.Result;
import com.seckill.stock.entity.Stock;
import com.seckill.stock.service.StockService;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.annotations.Param;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 库存控制器
 * 处理库存相关的HTTP请求
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 库存控制器
 */
@Slf4j
@RestController
@RequestMapping("/stock")
public class StockController {

    @Autowired
    private StockService stockService;

    /**
     * description TODO: 扣减库存（Redis Lua脚本原子操作）
     *
     * @param productId
     *            商品ID
     * @param num
     *            购买数量
     * @return 扣减结果
     */
    @PostMapping("/deduct")
    public Result deductStock(@RequestParam("orderNo") String orderNo,
                              @RequestParam("product_id") Long productId, @RequestParam("buy_num") Integer num) {
        boolean success = stockService.deductStockWithLock(orderNo,productId, num);
        if (success) {
            return Result.success("库存扣减成功");
        }
        return Result.error("库存不足");
    }

    /**
     * description TODO: Redis预扣减（用于秒杀场景，先扣Redis再异步扣数据库）
     *
     * @param productId
     *            商品ID
     * @param num
     *            购买数量
     * @return 扣减结果
     */
    @PostMapping("/deduct/redis")
    public Result deductStockFromRedis(@RequestParam("product_id") Long productId,
                                       @RequestParam("buy_num") Integer num) {
        boolean success = stockService.deductStockFromRedis(productId, num);
        if (success) {
            return Result.success("库存扣减成功");
        }
        return Result.error("库存不足");
    }

    /**
     * description TODO: 库存预热（将数据库库存加载到Redis）
     *
     * @param productId
     *            商品ID
     * @return 预热结果
     */
    @PostMapping("/warm")
    public Result warmStock(@RequestParam("product_id") Long productId) {
        return stockService.warmStock(productId);
    }

    /**
     * description TODO: 批量库存预热（所有秒杀商品）
     *
     * @return 预热结果
     */
    @PostMapping("/warm/all")
    public Result warmAllStock() {
        return stockService.warmAllStock();
    }

    /**
     * description TODO: 归还库存
     *
     * @param productId
     *            商品ID
     * @param num
     *            归还数量
     * @return 归还结果
     */
    @PostMapping("/return")
    public Result returnStock(@RequestParam("product_id") Long productId, @RequestParam("buy_num") Integer num) {
        stockService.returnStock(productId, num);
        stockService.returnStockToRedis(productId, num);
        return Result.success("库存归还成功");
    }

    /**
     * description TODO: 查询库存（优先从Redis查询）
     *
     * @param productId
     *            商品ID
     * @return 库存信息
     */
    @GetMapping("/{productId}")
    public Result getStock(@PathVariable Long productId) {
        return stockService.getStockInfo(productId);
    }

    /**
     * description TODO: 查询Redis库存
     *
     * @param productId
     *            商品ID
     * @return Redis库存
     */
    @GetMapping("/redis/{productId}")
    public Result getRedisStock(@PathVariable Long productId) {
        return stockService.getRedisStock(productId);
    }

    /**
     * description TODO: 查询所有库存
     *
     * @return 库存列表
     */
    @GetMapping("/list")
    public Result list() {
        List<Stock> stocks = stockService.list();
        return Result.success(stocks);
    }

    /**
     * description TODO: 增加库存（进货）
     *
     * @param productId
     *            商品ID
     * @param num
     *            增加数量
     * @return 操作结果
     */
    @PostMapping("/add")
    public Result addStock(@RequestParam("product_id") Long productId, @RequestParam("num") Integer num) {
        return stockService.addStock(productId, num);
    }

    /**
     * description TODO: 增加秒杀库存
     *
     * @param productId
     *            商品ID
     * @param num
     *            增加数量
     * @return 操作结果
     */
    @PostMapping("/add/seckill")
    public Result addSeckillStock(@RequestParam("product_id") Long productId, @RequestParam("num") Integer num) {
        return stockService.addSeckillStock(productId, num);
    }
}

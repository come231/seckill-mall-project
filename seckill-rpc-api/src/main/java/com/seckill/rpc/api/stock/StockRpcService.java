package com.seckill.rpc.api.stock;

import com.seckill.common.core.Result;
import com.seckill.common.dto.StockDTO;

import java.util.Map;

/** 库存服务 Dubbo 接口（替代原 Feign） */
public interface StockRpcService {
    //预扣减Redis库存
    Result deductStockFromRedis(Long productId, Integer num);
    /**
     * 订单取消时释放库存（幂等）。库存侧按这张订单"扣过 DB 没有"决定：扣过 → DB 与 Redis 都加回；没扣过 →
     * 只加回 Redis，并让之后迟到的扣减消息失效。必须在订单置为已取消之前调用并确认成功。
     *
     * @param lines productId → 数量
     * @return code=200 成功；订单正被库存侧处理（锁被占用）或其它故障时 code!=200，调用方应让取消失败并允许重试
     */
    Result releaseStock(String orderNo, Map<Long, Integer> lines);
    //归还Redis库存
    Result returnRedisStock(Map<Long,Integer> products);

    /**
     * 按商品ID查询库存(只读),供客服机器人等调用。
     *
     * <p>对应原 {@code GET /stock/internal/{productId}}。<b>只回传库存字段本身,
     * 不做任何扣减/预热副作用。</b>注意商品表 product.num 是「销量」而非库存,
     * 客服报库存必须走这里。</p>
     *
     * @return {@code data=null} 表示该商品还没有库存行(正常业务结果,不是错误)
     */
    Result<StockDTO> getStockByProductId(Long productId);
}

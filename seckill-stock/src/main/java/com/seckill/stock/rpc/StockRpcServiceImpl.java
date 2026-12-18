package com.seckill.stock.rpc;

import com.seckill.common.core.Result;
import com.seckill.common.dto.StockDTO;
import com.seckill.common.util.BeanConvertUtils;
import com.seckill.stock.entity.Stock;
import com.seckill.stock.reservation.StockReservation;
import com.seckill.stock.service.StockService;
import com.seckill.rpc.api.stock.StockRpcService;
import lombok.RequiredArgsConstructor;
import org.apache.dubbo.config.annotation.DubboService;

import java.util.Map;

@DubboService
@RequiredArgsConstructor
public class StockRpcServiceImpl implements StockRpcService {

    private final StockService stockService;
    private final StockReservation stockReservation;

    @Override
    public Result deductStockFromRedis(Long productId, Integer num) {
        boolean ok = stockService.deductStockFromRedis(productId, num);
        return ok ? Result.success("库存扣减成功") : Result.error("库存不足");
    }

    @Override
    public Result releaseStock(String orderNo, Map<Long, Integer> lines) {
        try {
            StockReservation.ReleaseOutcome outcome = stockReservation.release(orderNo, lines);
            return Result.success("库存释放成功: " + outcome);
        } catch (StockReservation.LockBusyException e) {
            return Result.error("订单库存正在处理，请稍后重试");
        }
    }

    @Override
    public Result returnRedisStock(Map<Long,Integer> products) {
        for(Map.Entry<Long,Integer> product:products.entrySet()){
            stockService.returnStockToRedis(product.getKey(), product.getValue());
        }
        return Result.success("redis库存归还成功");
    }

    /**
     * {@inheritDoc}
     *
     * <p>{@code data=null} 当成功结果返回(不是错误):「该商品还没有库存行」是正常业务状态,
     * 消费端据此回「暂时查不到库存」,若回 {@code Result.error} 会被折成"库存服务不可用",话术就跑偏了。</p>
     */
    @Override
    public Result<StockDTO> getStockByProductId(Long productId) {
        Stock stock = stockService.getStockByProductId(productId);
        // Stock → StockDTO:三个字段同名同类型,整对象拷贝安全;
        // Stock 继承来的 createTime/updateTime/version 在 DTO 里没有对应属性,会被静默忽略,这是预期行为。
        return Result.success(BeanConvertUtils.convert(stock, StockDTO.class));
    }

}

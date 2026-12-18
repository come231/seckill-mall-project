package com.seckill.stock.reservation;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.seckill.stock.entity.Stock;
import com.seckill.stock.mapper.StockMapper;
import com.seckill.stock.service.StockService;
import java.util.List;
import javax.annotation.Resource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class MysqlRedisStockStore implements StockStore {

    @Resource
    private StockMapper stockMapper;
    @Resource
    private StockService stockService;
    @Resource
    private PlatformTransactionManager transactionManager;

    @Override
    public boolean deduct(Long productId, int num) {
        return stockMapper.deductStockAtom(productId, num) > 0;
    }

    @Override
    public Long deductAll(List<StockReservation.Item> items) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        return tx.execute(status -> {
            for (StockReservation.Item item : items) {
                if (stockMapper.deductStockAtom(item.productId, item.num) <= 0) {
                    status.setRollbackOnly();
                    return item.productId;
                }
            }
            return null;
        });
    }

    @Override
    public boolean hasStockRow(Long productId) {
        return stockMapper.selectCount(new QueryWrapper<Stock>().eq("product_id", productId)) > 0;
    }

    @Override
    public void restore(Long productId, int num) {
        stockMapper.restoreAtom(productId, num);
    }

    @Override
    public void returnRedis(Long productId, int num) {
        stockService.returnStockToRedis(productId, num);
    }
}

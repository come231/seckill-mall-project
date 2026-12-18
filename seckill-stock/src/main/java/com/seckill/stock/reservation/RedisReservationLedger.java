package com.seckill.stock.reservation;

import com.seckill.common.constant.RedisConstant;
import com.seckill.common.util.RedisUtil;
import com.seckill.common.util.RedissonUtil;
import java.util.concurrent.TimeUnit;
import javax.annotation.Resource;
import org.springframework.stereotype.Component;

@Component
public class RedisReservationLedger implements ReservationLedger {

    @Resource
    private RedisUtil redisUtil;
    @Resource
    private RedissonUtil redissonUtil;

    @Override
    public String get(String orderNo) {
        Object v = redisUtil.get(RedisConstant.ORDER_STOCK_SYNC_PROCESSED + orderNo);
        if (v != null) {
            return v.toString();
        }
        // 兼容上线前购物车订单写下的旧标记（值 "1"=已扣减 / "0"=已补偿）；过渡期 24 小时后可去掉
        Object legacy = redisUtil.get(RedisConstant.ORDER_STOCK_CART_BATCH_DONE + orderNo);
        return legacy == null ? null : legacy.toString();
    }

    @Override
    public void put(String orderNo, String mark) {
        redisUtil.set(RedisConstant.ORDER_STOCK_SYNC_PROCESSED + orderNo, mark,
            RedisConstant.ORDER_STOCK_MARK_TTL_DAYS, TimeUnit.DAYS);
    }

    @Override
    public boolean tryLock(String orderNo) {
        return redissonUtil.tryLock(RedisConstant.LOCK_STOCK_DEDUCT_MSG + orderNo, 0, TimeUnit.SECONDS);
    }

    @Override
    public void unlock(String orderNo) {
        redissonUtil.unlock(RedisConstant.LOCK_STOCK_DEDUCT_MSG + orderNo);
    }
}

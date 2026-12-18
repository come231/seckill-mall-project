package com.seckill.stock.reservation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 订单级的库存 DB 预定：扣减、库存不足补偿、取消释放，全部收在这一个 module 里。
 *
 * <p>interface 只有两个操作：
 * <ul>
 * <li>{@link #reserve}：按订单扣 DB 库存。多行订单在一个事务里全成功或全回滚；单商品订单就是一行的订单；</li>
 * <li>{@link #release}：订单取消时把库存还回去。还多少由"这单实际扣过没有"决定。</li>
 * </ul>
 *
 * <p>每张订单在 {@link ReservationLedger} 里有一个状态标记，是整套幂等与时序的唯一依据：
 * <pre>
 *   (无) --reserve成功--> 1(已扣减) --release--> R(已释放)
 *   (无) --reserve库存不足--> 0(已补偿)
 *   (无) --release--> R   此后迟到的 reserve 看到 R 直接跳过，不会扣一份永远没人还的库存
 * </pre>
 * 同一订单的 reserve / release 用同一把按订单号的锁互斥，避免"DB 已提交、标记还没写"的瞬间被 release 误判。
 *
 * <p>已知窗口：DB 提交与写标记不在同一事务，二者之间进程崩溃，重投时会多扣（或多还）一次；
 * 窗口极小，且 StockCheckTask 周期性对账 Redis 与 MySQL。要彻底消除需要把去重落到 DB 唯一键。
 */
@Slf4j
@Component
public class StockReservation {

    public static final String MARK_DEDUCTED = "1";
    public static final String MARK_COMPENSATED = "0";
    public static final String MARK_RELEASED = "R";

    public enum Outcome {
        /** 本次完成了 DB 扣减 */
        DONE,
        /** 该订单已处理过（已扣减 / 已补偿 / 已释放），本次未做任何事 */
        ALREADY_DONE,
        /** DB 库存不足：已关单并回补 Redis 预扣 */
        INSUFFICIENT
    }

    public enum ReleaseOutcome {
        /** 之前扣过 DB：DB 与 Redis 都已加回 */
        RESTORED,
        /** 之前没扣过 DB（或还没来得及扣）：只加回了 Redis，并让迟到的 reserve 失效 */
        REDIS_ONLY,
        /** 已补偿或已释放过，本次未做任何事 */
        ALREADY
    }

    /** 同一订单正被别人处理（reserve 靠 MQ 重投，release 由调用方重试）。 */
    public static class LockBusyException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public LockBusyException(String orderNo) {
            super("库存订单锁被占用 orderNo=" + orderNo);
        }
    }

    /** 订单里的一行。 */
    public static final class Item {
        public final Long productId;
        public final int num;

        public Item(Long productId, int num) {
            this.productId = productId;
            this.num = num;
        }
    }

    /** 单商品订单（秒杀消息体）。userId 用于库存不足时关单，允许为 null（只会跳过关单）。 */
    public static final class SingleOrder {
        public final String orderNo;
        public final Long userId;
        public final Long productId;
        public final int num;

        public SingleOrder(String orderNo, Long userId, Long productId, int num) {
            this.orderNo = orderNo;
            this.userId = userId;
            this.productId = productId;
            this.num = num;
        }

        /** 从 MQ 消息体解析；字段缺失 / 数字非法 / num<=0 返回 null（这种消息重试也不会变好）。 */
        public static SingleOrder fromMessage(Map<String, Object> map) {
            try {
                Object orderNo = map.get("orderNo");
                Object productId = map.get("productId");
                Object num = map.get("num");
                if (orderNo == null || productId == null || num == null) {
                    return null;
                }
                int n = Integer.parseInt(num.toString());
                if (n <= 0) {
                    return null;
                }
                Object userId = map.get("userId");
                return new SingleOrder(orderNo.toString(), userId == null ? null : Long.valueOf(userId.toString()),
                    Long.valueOf(productId.toString()), n);
            } catch (NumberFormatException e) {
                return null;
            }
        }

        List<Item> asItems() {
            List<Item> items = new ArrayList<>(1);
            items.add(new Item(productId, num));
            return items;
        }
    }

    private final StockStore store;
    private final ReservationLedger ledger;
    private final OrderCloser orderCloser;

    public StockReservation(StockStore store, ReservationLedger ledger, OrderCloser orderCloser) {
        this.store = store;
        this.ledger = ledger;
        this.orderCloser = orderCloser;
    }

    /**
     * 扣一张订单的 DB 库存（可多行，全成功或全回滚）。
     *
     * @throws LockBusyException 同一订单正被处理
     */
    public Outcome reserve(String orderNo, Long userId, List<Item> items) {
        List<Item> merged = merge(items);
        lockOrThrow(orderNo);
        try {
            if (ledger.get(orderNo) != null) {
                return Outcome.ALREADY_DONE;
            }
            return doReserve(orderNo, userId, merged);
        } finally {
            ledger.unlock(orderNo);
        }
    }

    /**
     * 批量扣减单商品订单（batch 消费策略）：同商品的多张订单聚合成一条 UPDATE，聚合失败（库存不足）时
     * 退回逐单，这样库存够其中几单时不会整组被误判。同一批内重复的 orderNo 只处理第一条。
     *
     * <p>个别订单锁被占用时，其余订单照常处理，最后抛 {@link LockBusyException}，调用方应保留这批消息重试
     * （已处理的订单有标记，重试安全）。
     *
     * @return orderNo → 结果，保持输入顺序（不含锁忙的订单）
     */
    public Map<String, Outcome> reserveBatch(List<SingleOrder> orders) {
        Map<String, Outcome> result = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        List<String> locked = new ArrayList<>();
        List<String> busy = new ArrayList<>();
        Map<Long, List<SingleOrder>> byProduct = new LinkedHashMap<>();
        try {
            for (SingleOrder o : orders) {
                if (!seen.add(o.orderNo)) {
                    continue;
                }
                if (!ledger.tryLock(o.orderNo)) {
                    busy.add(o.orderNo);
                    continue;
                }
                locked.add(o.orderNo);
                if (ledger.get(o.orderNo) != null) {
                    result.put(o.orderNo, Outcome.ALREADY_DONE);
                    continue;
                }
                byProduct.computeIfAbsent(o.productId, k -> new ArrayList<>()).add(o);
            }
            for (Map.Entry<Long, List<SingleOrder>> entry : byProduct.entrySet()) {
                List<SingleOrder> group = entry.getValue();
                if (group.size() > 1) {
                    int sum = group.stream().mapToInt(o -> o.num).sum();
                    if (store.deduct(entry.getKey(), sum)) {
                        for (SingleOrder o : group) {
                            ledger.put(o.orderNo, MARK_DEDUCTED);
                            result.put(o.orderNo, Outcome.DONE);
                        }
                        continue;
                    }
                    log.warn("聚合扣减库存不足，退回逐单 productId={} 订单数={} 合计={}", entry.getKey(), group.size(), sum);
                }
                for (SingleOrder o : group) {
                    result.put(o.orderNo, doReserve(o.orderNo, o.userId, o.asItems()));
                }
            }
        } finally {
            for (String orderNo : locked) {
                ledger.unlock(orderNo);
            }
        }
        if (!busy.isEmpty()) {
            throw new LockBusyException(busy.toString());
        }
        return result;
    }

    /**
     * 订单取消时释放库存。必须在订单状态改为已取消<b>之前</b>调用并确认成功。
     *
     * @param lines productId → 数量（调用方从订单明细或下单快照得到）
     * @throws LockBusyException 同一订单正被 reserve 处理，稍后重试
     */
    public ReleaseOutcome release(String orderNo, Map<Long, Integer> lines) {
        lockOrThrow(orderNo);
        try {
            String mark = ledger.get(orderNo);
            if (MARK_COMPENSATED.equals(mark) || MARK_RELEASED.equals(mark)) {
                return ReleaseOutcome.ALREADY;
            }
            boolean deducted = MARK_DEDUCTED.equals(mark);
            for (Map.Entry<Long, Integer> line : lines.entrySet()) {
                if (deducted) {
                    store.restore(line.getKey(), line.getValue());
                }
                store.returnRedis(line.getKey(), line.getValue());
            }
            ledger.put(orderNo, MARK_RELEASED);
            return deducted ? ReleaseOutcome.RESTORED : ReleaseOutcome.REDIS_ONLY;
        } finally {
            ledger.unlock(orderNo);
        }
    }

    private Outcome doReserve(String orderNo, Long userId, List<Item> items) {
        Long failed = items.size() == 1
            ? (store.deduct(items.get(0).productId, items.get(0).num) ? null : items.get(0).productId)
            : store.deductAll(items);
        if (failed == null) {
            ledger.put(orderNo, MARK_DEDUCTED);
            return Outcome.DONE;
        }
        if (store.hasStockRow(failed)) {
            log.error("DB 库存不足，补偿 orderNo={} productId={}", orderNo, failed);
        } else {
            log.error("DB 无库存行（按库存不足补偿）orderNo={} productId={}", orderNo, failed);
        }
        // 先关单再回补：关单失败会抛出、此时 Redis 还没回补，重试不会重复回补
        if (userId != null) {
            orderCloser.closeForInsufficientStock(orderNo, userId);
        } else {
            log.warn("消息缺少 userId，无法关单 orderNo={}", orderNo);
        }
        for (Item item : items) {
            store.returnRedis(item.productId, item.num);
        }
        ledger.put(orderNo, MARK_COMPENSATED);
        return Outcome.INSUFFICIENT;
    }

    private void lockOrThrow(String orderNo) {
        if (!ledger.tryLock(orderNo)) {
            throw new LockBusyException(orderNo);
        }
    }

    /** 同一商品出现多行时合并数量，保持首次出现的顺序。 */
    private static List<Item> merge(List<Item> items) {
        Map<Long, Integer> sum = new LinkedHashMap<>();
        for (Item item : items) {
            sum.merge(item.productId, item.num, Integer::sum);
        }
        List<Item> out = new ArrayList<>(sum.size());
        sum.forEach((pid, n) -> out.add(new Item(pid, n)));
        return out;
    }
}

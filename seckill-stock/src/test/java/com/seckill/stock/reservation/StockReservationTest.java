package com.seckill.stock.reservation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.seckill.stock.reservation.StockReservation.Item;
import com.seckill.stock.reservation.StockReservation.LockBusyException;
import com.seckill.stock.reservation.StockReservation.Outcome;
import com.seckill.stock.reservation.StockReservation.ReleaseOutcome;
import com.seckill.stock.reservation.StockReservation.SingleOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 订单级库存预定的状态机：幂等、整单原子、补偿，以及 release 与迟到 reserve 的时序。全部走内存 adapter。 */
class StockReservationTest {

    private InMemoryStockStore store;
    private InMemoryLedger ledger;
    private List<String> closed;
    private RuntimeException closeFailure;
    private StockReservation reservation;

    @BeforeEach
    void setUp() {
        store = new InMemoryStockStore().withDb(1L, 10).withDb(2L, 10);
        ledger = new InMemoryLedger();
        closed = new ArrayList<>();
        closeFailure = null;
        reservation = new StockReservation(store, ledger, (orderNo, userId) -> {
            if (closeFailure != null) {
                throw closeFailure;
            }
            closed.add(orderNo + "@" + userId);
        });
    }

    private static List<Item> items(Object... pairs) {
        List<Item> out = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.add(new Item(((Number) pairs[i]).longValue(), (Integer) pairs[i + 1]));
        }
        return out;
    }

    private static Map<Long, Integer> lines(Object... pairs) {
        Map<Long, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.put(((Number) pairs[i]).longValue(), (Integer) pairs[i + 1]);
        }
        return out;
    }

    // ---------------- reserve ----------------

    @Test
    void reserveDeductsDbAndMarksDeducted() {
        assertEquals(Outcome.DONE, reservation.reserve("A", 7L, items(1, 3)));

        assertEquals(7, store.db.get(1L));
        assertEquals("1", ledger.marks.get("A"));
        assertTrue(closed.isEmpty());
        assertTrue(ledger.locks.isEmpty(), "锁必须释放");
    }

    @Test
    void redeliveredReserveDoesNotDeductAgain() {
        reservation.reserve("A", 7L, items(1, 3));

        assertEquals(Outcome.ALREADY_DONE, reservation.reserve("A", 7L, items(1, 3)));

        assertEquals(7, store.db.get(1L));
    }

    @Test
    void multiLineOrderIsAllOrNothingAndCompensatedOnce() {
        // 第 2 行库存不足 → 第 1 行也必须回滚
        store.db.put(2L, 1);

        assertEquals(Outcome.INSUFFICIENT, reservation.reserve("A", 7L, items(1, 3, 2, 5)));

        assertEquals(10, store.db.get(1L), "第一行已回滚");
        assertEquals(Collections.singletonList("A@7"), closed);
        assertEquals(3, store.redis.get(1L));
        assertEquals(5, store.redis.get(2L));
        assertEquals("0", ledger.marks.get("A"));

        // 补偿后重投：不会再关单、不会再回补
        assertEquals(Outcome.ALREADY_DONE, reservation.reserve("A", 7L, items(1, 3, 2, 5)));
        assertEquals(1, closed.size());
        assertEquals(3, store.redis.get(1L));
    }

    @Test
    void duplicateProductLinesAreMergedBeforeDeduct() {
        assertEquals(Outcome.DONE, reservation.reserve("A", 7L, items(1, 2, 1, 3)));

        assertEquals(5, store.db.get(1L));
        assertEquals(1, store.deductCalls);
    }

    @Test
    void missingStockRowIsTreatedAsInsufficient() {
        assertEquals(Outcome.INSUFFICIENT, reservation.reserve("A", 7L, items(99, 1)));

        assertEquals(1, store.redis.get(99L));
    }

    @Test
    void insufficientWithoutUserIdStillReturnsRedisButCannotClose() {
        assertEquals(Outcome.INSUFFICIENT, reservation.reserve("A", null, items(1, 99)));

        assertTrue(closed.isEmpty());
        assertEquals(99, store.redis.get(1L));
    }

    @Test
    void closeFailurePropagatesBeforeRedisReturnSoRetryCannotDoubleReturn() {
        closeFailure = new IllegalStateException("order rpc down");

        assertThrows(IllegalStateException.class, () -> reservation.reserve("A", 7L, items(1, 99)));

        assertTrue(store.redis.isEmpty());
        assertNull(ledger.marks.get("A"));
        assertTrue(ledger.locks.isEmpty(), "异常路径也要释放锁");
    }

    // ---------------- release ----------------

    @Test
    void releaseAfterReserveRestoresDbAndRedisAndIsIdempotent() {
        reservation.reserve("A", 7L, items(1, 3));

        assertEquals(ReleaseOutcome.RESTORED, reservation.release("A", lines(1, 3)));

        assertEquals(10, store.db.get(1L));
        assertEquals(3, store.redis.get(1L));
        assertEquals("R", ledger.marks.get("A"));
        assertEquals(ReleaseOutcome.ALREADY, reservation.release("A", lines(1, 3)));
        assertEquals(3, store.redis.get(1L), "重复 release 不能再还一次");
    }

    @Test
    void releaseBeforeReserveOnlyReturnsRedisAndLateReserveIsSkipped() {
        // 用户在消费者扣减之前取消订单
        assertEquals(ReleaseOutcome.REDIS_ONLY, reservation.release("A", lines(1, 3)));
        assertEquals(10, store.db.get(1L), "DB 没扣过就不能加");
        assertEquals(3, store.redis.get(1L));

        // 迟到的扣减消息：看到已释放标记，不能再扣一份没人还的库存
        assertEquals(Outcome.ALREADY_DONE, reservation.reserve("A", 7L, items(1, 3)));
        assertEquals(10, store.db.get(1L));
    }

    @Test
    void releaseAfterCompensationDoesNothing() {
        reservation.reserve("A", 7L, items(1, 99));
        int redisAfterCompensation = store.redis.get(1L);

        assertEquals(ReleaseOutcome.ALREADY, reservation.release("A", lines(1, 99)));

        assertEquals(redisAfterCompensation, store.redis.get(1L));
    }

    @Test
    void lockHeldBySomeoneElseMakesReserveAndReleaseFailFastWithoutSideEffects() {
        ledger.locks.add("A");

        assertThrows(LockBusyException.class, () -> reservation.reserve("A", 7L, items(1, 3)));
        assertThrows(LockBusyException.class, () -> reservation.release("A", lines(1, 3)));

        assertEquals(10, store.db.get(1L));
        assertTrue(store.redis.isEmpty());
        assertTrue(ledger.locks.contains("A"), "不能释放别人的锁");
    }

    // ---------------- reserveBatch ----------------

    private static SingleOrder order(String orderNo, long productId, int num) {
        return new SingleOrder(orderNo, 7L, productId, num);
    }

    @Test
    void batchAggregatesSameProductIntoOneUpdate() {
        Map<String, Outcome> r = reservation.reserveBatch(Arrays.asList(order("A", 1, 2), order("B", 1, 3)));

        assertEquals(Outcome.DONE, r.get("A"));
        assertEquals(Outcome.DONE, r.get("B"));
        assertEquals(5, store.db.get(1L));
        assertEquals(1, store.deductCalls);
        assertEquals("1", ledger.marks.get("B"));
        assertTrue(ledger.locks.isEmpty());
    }

    @Test
    void batchFallsBackToPerOrderWhenAggregateIsInsufficient() {
        store.db.put(1L, 4); // 合计 5 不够；A(2) 够、B(3) 够不了剩下的 2

        Map<String, Outcome> r = reservation.reserveBatch(Arrays.asList(order("A", 1, 2), order("B", 1, 3)));

        assertEquals(Outcome.DONE, r.get("A"));
        assertEquals(Outcome.INSUFFICIENT, r.get("B"));
        assertEquals(2, store.db.get(1L));
        assertEquals(Collections.singletonList("B@7"), closed);
        assertEquals(3, store.redis.get(1L));
    }

    @Test
    void batchSkipsProcessedAndDuplicateOrders() {
        reservation.reserve("DONE", 7L, items(1, 1));

        Map<String, Outcome> r = reservation.reserveBatch(
            Arrays.asList(order("A", 1, 2), order("A", 1, 2), order("DONE", 1, 1)));

        assertEquals(Outcome.DONE, r.get("A"));
        assertEquals(Outcome.ALREADY_DONE, r.get("DONE"));
        assertEquals(2, r.size());
        assertEquals(7, store.db.get(1L)); // 10 - 1(DONE) - 2(A)
    }

    @Test
    void batchBusyOrderIsLeftForRetryButOthersAreProcessed() {
        ledger.locks.add("BUSY");

        assertThrows(LockBusyException.class,
            () -> reservation.reserveBatch(Arrays.asList(order("BUSY", 1, 1), order("A", 1, 2))));

        assertEquals("1", ledger.marks.get("A"), "其它订单照常处理");
        assertNull(ledger.marks.get("BUSY"));
        assertEquals(8, store.db.get(1L));
        assertEquals(Collections.singleton("BUSY"), ledger.locks, "只剩别人持有的那把");
    }

    @Test
    void batchInfrastructureFailureStillReleasesAllLocks() {
        StockReservation failing = new StockReservation(store, ledger, (o, u) -> {
            throw new IllegalStateException("order rpc down");
        });

        assertThrows(IllegalStateException.class,
            () -> failing.reserveBatch(Arrays.asList(order("A", 1, 99), order("B", 2, 1))));

        assertTrue(ledger.locks.isEmpty());
    }

    // ---------------- SingleOrder.fromMessage ----------------

    @Test
    void fromMessageRejectsMissingOrIllegalFields() {
        assertNull(SingleOrder.fromMessage(Collections.singletonMap("orderNo", "A")));
        Map<String, Object> bad = new HashMap<>();
        bad.put("orderNo", "A");
        bad.put("productId", "x");
        bad.put("num", 1);
        assertNull(SingleOrder.fromMessage(bad));
        bad.put("productId", 1);
        bad.put("num", 0);
        assertNull(SingleOrder.fromMessage(bad));
        bad.put("num", "3");
        SingleOrder ok = SingleOrder.fromMessage(bad);
        assertEquals(3, ok.num);
        assertNull(ok.userId);
    }
}

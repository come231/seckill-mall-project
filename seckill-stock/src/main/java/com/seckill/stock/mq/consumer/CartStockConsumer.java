package com.seckill.stock.mq.consumer;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.stock.buffer.ProductMessageHotKeyBuffer;
import com.seckill.stock.reservation.StockReservation;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.stereotype.Component;

/**
 * 购物车订单：一条消息携带商品列表，在库存服务内同一事务扣 DB；任一行失败则整单回滚并关单、归还 Redis 预扣（见
 * {@link StockReservation#reserve}）。
 */
@Slf4j
@Component
@RocketMQMessageListener(
        topic = RocketMqConstant.CART_STOCK_DEDUCT_TOPIC,
        consumerGroup = RocketMqConstant.CART_STOCK_CONSUMER_GROUP,
        maxReconsumeTimes = 5)
public class CartStockConsumer implements RocketMQListener<MessageExt> {

    @Resource
    private StockReservation stockReservation;
    @Resource
    private RocketMQTemplate rocketMQTemplate;
    /**
     * 商品消息热点缓冲器。纯观测用途：只统计消息量、识别热点商品，
     * 不参与扣减决策，也不改变 StockReservation 整单事务的语义。
     */
    @Resource
    private ProductMessageHotKeyBuffer hotKeyBuffer;

    @Override
    public void onMessage(MessageExt messageExt) {
        try {
            String json = new String(messageExt.getBody(), StandardCharsets.UTF_8);
            @SuppressWarnings("unchecked")
            Map<String, Object> map = JSON.parseObject(json, Map.class);
            if (map == null) {
                log.warn("购物车库存消息体为空");
                return;
            }
            if (!"CART_BATCH".equals(map.get("bizType"))) {
                log.warn("非购物车整单消息，忽略 bizType={}", map.get("bizType"));
                return;
            }
            String orderNo = (String) map.get("orderNo");
            Long userId = toLong(map.get("userId"));
            Object rawItems = map.get("items");
            List<Map<String, Object>> items = parseCartOrderItemLines(rawItems);
            if (items.isEmpty()) {
                log.warn("购物车整单消息无明细 orderNo={}", orderNo);
                return;
            }
            log.info("购物车订单 DB 扣库存：同一事务内按列表循环处理，orderNo={} SKU 数={}", orderNo, items.size());
            Integer sum=0;
            for (int i = 0; i < items.size(); i++) {
                Map<String, Object> line = items.get(i);
                sum+=toInt(line.get("num"));
                log.info("  商品行 {}/{} productId={} num={}", i + 1, items.size(), line.get("productId"), line.get("num"));
                // 热点观测：购物车是一条消息带多个商品行，按行各记一笔。
                // 只记账，不参与扣减，也不影响下面那个「整单同一事务」的处理。
                // 传原始值，不用 toLong(...)：脏字段由观测层自己吞掉，不在处理路径上抛异常
                hotKeyBuffer.recordMessage(line.get("productId"));
            }
            List<StockReservation.Item> reserveItems = new ArrayList<>();
            for (Map<String, Object> line : items) {
                reserveItems.add(new StockReservation.Item(toLong(line.get("productId")), toInt(line.get("num"))));
            }
            // 整单一个事务：任一行库存不足 → 整单回滚、关单、回补 Redis（INSUFFICIENT，业务终态，不重试）。
            // 订单服务/DB/Redis 异常和订单锁被占用直接抛出，交给 RocketMQ 重投。
            StockReservation.Outcome outcome = stockReservation.reserve(orderNo, userId, reserveItems);
            if (outcome == StockReservation.Outcome.DONE) {
                // 订单创建成功通知
                sendOrderSuccessNotice(orderNo, (Long) map.get("orderId"), userId, 0L, sum);
            } else {
                log.warn("购物车订单未发成功通知 orderNo={} outcome={}", orderNo, outcome);
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            log.error("购物车库存消息处理失败", e);
            throw new RuntimeException("消费重试", e);
        }
    }

    /**
     * 将 MQ 消息里的 items（多为 JSONArray）转成统一的 List&lt;Map&gt;，保证后续按列表循环扣减时有完整行数据。
     */
    private static List<Map<String, Object>> parseCartOrderItemLines(Object rawItems) {
        if (rawItems == null) {
            return new ArrayList<>();
        }
        if (rawItems instanceof String) {
            JSONArray arr = JSON.parseArray((String) rawItems);
            return jsonArrayToLineMaps(arr);
        }
        if (rawItems instanceof JSONArray) {
            return jsonArrayToLineMaps((JSONArray) rawItems);
        }
        if (rawItems instanceof List) {
            return jsonArrayToLineMaps(JSON.parseArray(JSON.toJSONString(rawItems)));
        }
        return new ArrayList<>();
    }

    /**
     * 发送订单创建成功通知
     */
    private void sendOrderSuccessNotice(String orderNo, Long orderId, Long userId, Long productId, Integer num) {
        try {
            Map<String, Object> noticeMap = new HashMap<>();
            noticeMap.put("orderNo", orderNo);
            noticeMap.put("orderId", orderId);
            noticeMap.put("userId", userId);
            noticeMap.put("productId", productId);
            noticeMap.put("num", num);
            noticeMap.put("type", "order_created");
            noticeMap.put("title", "订单创建成功");
            noticeMap.put("content", String.format("您的订单 %s 已创建成功，等待支付。", orderNo));
            noticeMap.put("timestamp", System.currentTimeMillis());

            rocketMQTemplate.convertAndSend(RocketMqConstant.ORDER_SUCCESS_TOPIC, noticeMap);
            log.info("订单创建成功通知已发送，orderNo: {}", orderNo);
        } catch (Exception e) {
            log.error("发送订单创建成功通知失败", e);
        }
    }


    private static List<Map<String, Object>> jsonArrayToLineMaps(JSONArray arr) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (arr == null) {
            return out;
        }
        for (int i = 0; i < arr.size(); i++) {
            Object el = arr.get(i);
            Map<String, Object> line = new LinkedHashMap<>();
            if (el instanceof JSONObject) {
                JSONObject jo = (JSONObject) el;
                line.put("productId", jo.get("productId"));
                line.put("num", jo.get("num"));
            } else if (el instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) el;
                line.put("productId", m.get("productId"));
                line.put("num", m.get("num"));
            } else {
                continue;
            }
            out.add(line);
        }
        return out;
    }

    private static Long toLong(Object o) {
        if (o == null) {
            return null;
        }
        return Long.valueOf(o.toString());
    }

    private static Integer toInt(Object o) {
        if (o == null) {
            return null;
        }
        return Integer.valueOf(o.toString());
    }
}

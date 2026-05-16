package com.seckill.notice.mq.consumer;

import com.alibaba.fastjson.JSON;
import com.seckill.common.constant.RocketMqConstant;

import com.seckill.notice.entity.Notice;
import com.seckill.notice.service.NoticeService;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Map;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 通知消费者，处理订单相关消息 */
@Slf4j
@Component
public class NoticeConsumer {

    @Resource
    private NoticeService noticeService;

//    private final WebSocketService webSocketService;
//    private NoticeConsumer(WebSocketService webSocketService1){
//        this.webSocketService=webSocketService1;
//    }

    /** 订单创建成功通知消费者 */
    @Slf4j
    @Component
    @RocketMQMessageListener(topic = RocketMqConstant.ORDER_SUCCESS_TOPIC, consumerGroup = RocketMqConstant.NOTICE_ORDER_CREATED_GROUP)
    public static class OrderCreatedConsumer implements RocketMQListener<MessageExt> {

        @Resource
        private NoticeService noticeService;
//        @Autowired
//        private WebSocketService webSocketService;

        @Override
        public void onMessage(MessageExt message) {
            try {
                String json = new String(message.getBody(), StandardCharsets.UTF_8);
                Map<String, Object> map = JSON.parseObject(json, Map.class);

                String orderNo = (String) map.get("orderNo");
                Long orderId = toLong(map.get("orderId"));
                Long userId = toLong(map.get("userId"));
                Long productId = toLong(map.get("productId"));
                String title = (String) map.get("title");
                String content = (String) map.get("content");

                log.info("收到订单创建成功通知，orderNo: {}, userId: {}", orderNo, userId);

                // 保存通知到数据库
                Notice notice = new Notice();
                notice.setTitle(title != null ? title : "订单创建成功");
                notice.setContent(
                                content != null ? content : String.format("您的订单 %s 已创建成功，请及时支付。", orderNo));
                notice.setNoticeType(2); // 个人消息
                notice.setUserId(userId);
                notice.setAdminId(1L); // 默认管理员ID
                notice.setIsRead(0);
                notice.setCreateTime(LocalDateTime.now());

                noticeService.save(notice);

                String Id=userId.toString();
//                //实时发送消息到前端
//                webSocketService.sendMessage(content,Id);


                log.info("订单创建成功通知已保存，orderNo: {}", orderNo);
            } catch (Exception e) {
                log.error("处理订单创建成功通知失败", e);
                throw new RuntimeException("消费重试");
            }
        }
    }

    /** 订单支付成功通知消费者 */
    @Slf4j
    @Component
    @RocketMQMessageListener(topic = RocketMqConstant.ORDER_PAY_TOPIC, consumerGroup = RocketMqConstant.NOTICE_ORDER_PAID_GROUP)
    public static class OrderPaidConsumer implements RocketMQListener<MessageExt> {

        @Resource
        private NoticeService noticeService;

        @Override
        public void onMessage(MessageExt message) {
            try {
                String json = new String(message.getBody(), StandardCharsets.UTF_8);
                Map<String, Object> map = JSON.parseObject(json, Map.class);

                String orderNo = (String) map.get("orderNo");
                Long orderId = toLong(map.get("orderId"));
                Long userId = toLong(map.get("userId"));
                String title = (String) map.get("title");
                String content = (String) map.get("content");

                log.info("收到订单支付成功通知，orderNo: {}, userId: {}", orderNo, userId);

                // 保存通知到数据库
                Notice notice = new Notice();
                notice.setTitle(title != null ? title : "订单支付成功");
                notice.setContent(
                                content != null ? content : String.format("您的订单 %s 已支付成功，等待商家发货。", orderNo));
                notice.setNoticeType(2); // 个人消息
                notice.setUserId(userId);
                notice.setAdminId(1L); // 默认管理员ID
                notice.setIsRead(0);
                notice.setCreateTime(LocalDateTime.now());

                noticeService.save(notice);
                log.info("订单支付成功通知已保存，orderNo: {}", orderNo);
            } catch (Exception e) {
                log.error("处理订单支付成功通知失败", e);
                throw new RuntimeException("消费重试");
            }
        }
    }

    /** 订单发货通知消费者 */
    @Slf4j
    @Component
    @RocketMQMessageListener(topic = RocketMqConstant.ORDER_DELIVER_TOPIC, consumerGroup = RocketMqConstant.NOTICE_ORDER_DELIVERED_GROUP)
    public static class OrderDeliveredConsumer implements RocketMQListener<MessageExt> {

        @Resource
        private NoticeService noticeService;

        @Override
        public void onMessage(MessageExt message) {
            try {
                String json = new String(message.getBody(), StandardCharsets.UTF_8);
                Map<String, Object> map = JSON.parseObject(json, Map.class);

                String orderNo = (String) map.get("orderNo");
                Long orderId = toLong(map.get("orderId"));
                Long userId = toLong(map.get("userId"));
                String title = (String) map.get("title");
                String content = (String) map.get("content");

                log.info("收到订单发货通知，orderNo: {}, userId: {}", orderNo, userId);

                // 保存通知到数据库
                Notice notice = new Notice();
                notice.setTitle(title != null ? title : "订单已发货");
                notice.setContent(
                                content != null ? content : String.format("您的订单 %s 已发货，请关注物流信息。", orderNo));
                notice.setNoticeType(2); // 个人消息
                notice.setUserId(userId);
                notice.setAdminId(1L); // 默认管理员ID
                notice.setIsRead(0);
                notice.setCreateTime(LocalDateTime.now());

                noticeService.save(notice);
                log.info("订单发货通知已保存，orderNo: {}", orderNo);
            } catch (Exception e) {
                log.error("处理订单发货通知失败", e);
                throw new RuntimeException("消费重试");
            }
        }
    }

    // 工具方法
    private static Long toLong(Object o) {
        if (o == null)
            return null;
        return Long.valueOf(o.toString());
    }
}

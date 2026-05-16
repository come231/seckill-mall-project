package com.seckill.order.controller.admin;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.common.core.Result;
import com.seckill.order.entity.Order;
import com.seckill.order.service.OrderService;
import com.seckill.order.vo.OrderVO;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 管理员订单控制器
 * 处理管理员后台订单相关操作
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 管理员订单控制器
 */
@Slf4j
@RestController
@RequestMapping("/admin/order")
public class AdminOrderController {

    @Autowired
    private OrderService orderService;

    @Autowired
    private RocketMQTemplate rocketMQTemplate;

    /**
     * description TODO: 分页查询订单列表
     *
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @param status
     *            订单状态
     * @return 订单分页列表
     */
    @GetMapping("/list")
    public Result list(
                    @RequestParam(defaultValue = "1") Integer page,
                    @RequestParam(defaultValue = "10") Integer size,
                    @RequestParam(required = false) Integer status) {
        IPage<OrderVO> orderPage = orderService.pageAdminOrders(page, size, status);
        return Result.success(orderPage);
    }

    /**
     * description TODO: 根据ID查询订单详情
     *
     * @param id
     *            订单ID
     * @return 订单详情
     */
    @GetMapping("/{id}")
    public Result getById(@PathVariable Long id) {
        OrderVO vo = orderService.getOrderVoById(id);
        if (vo == null) {
            return Result.error("订单不存在");
        }
        return Result.success(vo);
    }

    /**
     * description TODO: 订单发货
     *
     * @param id
     *            订单ID
     * @return 发货结果
     */
    @PutMapping("/deliver/{id}")
    public Result deliver(@PathVariable Long id) {
        Order order = orderService.getById(id);
        if (order == null) {
            return Result.error("订单不存在");
        }
        if (order.getStatus() != 1) {
            return Result.error("订单状态异常");
        }

        // 更新订单状态为已发货
        order.setStatus(3);
        orderService.updateById(order);

        // 发送发货通知
        sendDeliverNotice(order);

        return Result.success("发货成功");
    }

    /**
     * 发送订单发货通知
     *
     * @param order
     *            订单实体
     */
    private void sendDeliverNotice(Order order) {
        try {
            Map<String, Object> noticeMap = new HashMap<>();
            noticeMap.put("orderNo", order.getOrderNo());
            noticeMap.put("orderId", order.getId());
            noticeMap.put("userId", order.getUserId());
            noticeMap.put("title", "订单已发货");
            noticeMap.put("content", String.format("您的订单 %s 已发货，请关注物流信息。", order.getOrderNo()));
            noticeMap.put("timestamp", System.currentTimeMillis());

            rocketMQTemplate.convertAndSend(RocketMqConstant.ORDER_DELIVER_TOPIC, noticeMap);
            log.info("订单发货通知已发送，orderNo: {}", order.getOrderNo());
        } catch (Exception e) {
            log.error("发送订单发货通知失败", e);
        }
    }
}

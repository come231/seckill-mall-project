package com.seckill.order.controller;

import com.seckill.common.core.Result;
import com.seckill.common.util.IsoDateUtils;
import com.seckill.order.service.OrderService;
import com.seckill.order.vo.OrderSearchVO;
import com.seckill.order.vo.OrderVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * 订单内部服务控制器
 * 供其他服务内部调用
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 订单内部服务控制器
 */
@RestController
@RequestMapping("/order/internal")
public class OrderInternalController {

    @Autowired
    private OrderService orderService;

    /**
     * description TODO: 库存不足时取消订单
     * 供库存服务调用
     *
     * @param orderNo
     *            订单号
     * @param userId
     *            用户ID
     * @return 取消结果
     */
    @PostMapping("/cancel-by-stock")
    public Result cancelOrderByStock(@RequestParam String orderNo, @RequestParam Long userId) {
        return orderService.cancelOrderByStock(orderNo, userId);
    }

    /**
     * description TODO: 根据订单号查询订单信息
     * 供库存服务消费半消息时解析
     *
     * @param orderNo
     *            订单号
     * @return 订单信息
     */
    @GetMapping("/by-order-no")
    public Result getOrderByOrderNo(@RequestParam String orderNo) {
        return orderService.getOrderByOrderNoInternal(orderNo);
    }

    /**
     * description TODO: 按订单号查询完整订单(含明细)
     * 供客服机器人等外部只读调用;data=null 表示订单不存在或不属于该用户
     *
     * @param orderNo
     *            订单号
     * @param userId
     *            归属校验(可选):传了则只返回该用户自己的订单,防止拿别人的订单号查到明细
     * @return 订单详情 VO(含 items)
     */
    @GetMapping("/detail/by-order-no")
    public Result<OrderVO> detailByOrderNo(@RequestParam String orderNo,
                                           @RequestParam(required = false) Long userId) {
        return Result.success(orderService.getDetailByOrderNo(orderNo, userId));
    }

    /**
     * description TODO: 按用户检索订单(客服机器人只读调用)
     * 支持商品名模糊 + 下单时间区间 + 状态过滤,全部条件可空;不需要订单号
     *
     * @param userId
     *            用户ID(必填)
     * @param productKeyword
     *            商品名称关键词(模糊;可空)
     * @param dateFrom
     *            下单时间起 yyyy-MM-dd(可空)
     * @param dateTo
     *            下单时间止 yyyy-MM-dd(可空)
     * @param status
     *            订单状态(可空)
     * @param limit
     *            最多返回条数(默认 10、上限 20)
     * @return 总数 + 金额合计 + 订单明细列表
     */
    @GetMapping("/list")
    public Result<OrderSearchVO> listByUser(@RequestParam Long userId,
                                            @RequestParam(required = false) String productKeyword,
                                            @RequestParam(required = false) String dateFrom,
                                            @RequestParam(required = false) String dateTo,
                                            @RequestParam(required = false) Integer status,
                                            @RequestParam(required = false) Integer limit) {
        if (userId == null) {
            return Result.error("userId 不能为空");
        }
        LocalDate from;
        LocalDate to;
        try {
            // 宽容解析:Feign 给可选参数会发空串,模型也可能递 "上周" 这类自然语言
            from = IsoDateUtils.parseDate(dateFrom, "dateFrom");
            to = IsoDateUtils.parseDate(dateTo, "dateTo");
        } catch (DateTimeParseException e) {
            return Result.error("日期格式应为 yyyy-MM-dd,收到:" + e.getParsedString());
        }
        return Result.success(orderService.searchUserOrders(userId, productKeyword, from, to, status, limit));
    }
}

package com.seckill.rpc.api.order;

import com.seckill.common.core.Result;
import com.seckill.common.dto.OrderDetailDTO;
import com.seckill.common.dto.OrderSearchDTO;

/** 订单内部能力 Dubbo 接口（替代原 Feign，对应 /order/internal） */
public interface OrderRpcService {

    Result cancelOrderByStock(String orderNo, Long userId);

    Result getOrderByOrderNo(String orderNo);

    /**
     * 按订单号查询完整订单(含明细),供客服机器人等只读调用。
     *
     * <p>对应原 HTTP 的 {@code GET /order/internal/detail/by-order-no}。</p>
     *
     * @param orderNo 订单号
     * @param userId  归属校验(可空):传了则只返回该用户自己的订单,防止拿别人的订单号查到明细
     * @return {@code data=null} 表示订单不存在或不属于该用户(注意:这是正常业务结果,不是错误)
     */
    Result<OrderDetailDTO> getOrderDetail(String orderNo, Long userId);

    /**
     * 按用户检索订单(客服机器人只读调用),支持商品名模糊 + 下单时间区间 + 状态过滤,全部条件可空。
     *
     * <p>对应原 HTTP 的 {@code GET /order/internal/list}。日期用 String 而非 LocalDate:
     * 原 HTTP 版本就是 String,宽容解析统一收敛在 provider 侧的 {@code IsoDateUtils},
     * 避免两条入口的容错行为分叉。</p>
     *
     * @param userId         用户ID(必填)
     * @param productKeyword 商品名称关键词(模糊;可空)
     * @param dateFrom       下单时间起 yyyy-MM-dd(可空)
     * @param dateTo         下单时间止 yyyy-MM-dd(可空)
     * @param status         订单状态(可空)
     * @param limit          最多返回条数(默认 10、上限 20)
     */
    Result<OrderSearchDTO> searchUserOrders(Long userId, String productKeyword,
                                            String dateFrom, String dateTo, Integer status, Integer limit);
}

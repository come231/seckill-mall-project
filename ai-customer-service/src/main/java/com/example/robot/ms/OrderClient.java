package com.example.robot.ms;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 商城订单服务 Feign 客户端(url 直连,不接服务发现/网关;演示期指向本机 8060)。
 * 服务端:seckill-order Boot2.7;仅调用其免鉴权 internal 只读端点。
 *
 * <p>可选参数一律标 {@code required = false}:否则 Feign 会为 null 拼出 `?status=`,服务端解析成空串。</p>
 */
@FeignClient(name = "seckill-order", contextId = "robotOrderClient",
        url = "${robot.ms.order-url:http://127.0.0.1:8060}")
public interface OrderClient {

    /**
     * 按订单号查完整订单(含 order_item 明细)。data=null 表示订单不存在、或不属于该 userId。
     *
     * @param userId 归属校验;非空时服务端只返回该用户自己的订单
     */
    @GetMapping("/order/internal/detail/by-order-no")
    FeignResp<OrderDetailDto> detailByOrderNo(@RequestParam("orderNo") String orderNo,
                                              @RequestParam(value = "userId", required = false) Long userId);

    /**
     * 按用户检索订单(客服「不用订单号查订单」的主入口)。条件全部可空,空则不加该条件。
     *
     * @param userId         用户ID(必填)
     * @param productKeyword 商品名称关键词(模糊匹配 order_item.product_name)
     * @param dateFrom       下单时间起 yyyy-MM-dd
     * @param dateTo         下单时间止 yyyy-MM-dd(含当天)
     * @param status         订单状态(-1/0/1/2/3)
     * @param limit          最多返回条数(服务端默认 10、上限 20)
     */
    @GetMapping("/order/internal/list")
    FeignResp<OrderSearchDto> listByUser(@RequestParam("userId") Long userId,
                                         @RequestParam(value = "productKeyword", required = false) String productKeyword,
                                         @RequestParam(value = "dateFrom", required = false) String dateFrom,
                                         @RequestParam(value = "dateTo", required = false) String dateTo,
                                         @RequestParam(value = "status", required = false) Integer status,
                                         @RequestParam(value = "limit", required = false) Integer limit);
}

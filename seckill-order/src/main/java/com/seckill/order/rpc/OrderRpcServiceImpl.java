package com.seckill.order.rpc;

import com.seckill.common.core.Result;
import com.seckill.common.dto.OrderDetailDTO;
import com.seckill.common.dto.OrderItemDTO;
import com.seckill.common.dto.OrderSearchDTO;
import com.seckill.common.util.BeanConvertUtils;
import com.seckill.common.util.IsoDateUtils;
import com.seckill.order.entity.OrderItem;
import com.seckill.order.service.OrderService;
import com.seckill.order.vo.OrderSearchVO;
import com.seckill.order.vo.OrderVO;
import com.seckill.rpc.api.order.OrderRpcService;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService
@RequiredArgsConstructor
public class OrderRpcServiceImpl implements OrderRpcService {

    private final OrderService orderService;

    @Override
    public Result cancelOrderByStock(String orderNo, Long userId) {
        return orderService.cancelOrderByStock(orderNo, userId);
    }

    @Override
    public Result getOrderByOrderNo(String orderNo) {
        return orderService.getOrderByOrderNoInternal(orderNo);
    }

    /**
     * {@inheritDoc}
     *
     * <p>{@code null} 直接当成功结果返回(不是错误):「订单不存在」和「订单不属于你」对客服来说
     * 都是同一句话术,而 {@code Result.error} 会被消费端折成"服务不可用",话术就跑偏了。</p>
     */
    @Override
    public Result<OrderDetailDTO> getOrderDetail(String orderNo, Long userId) {
        return Result.success(toDetailDTO(orderService.getDetailByOrderNo(orderNo, userId)));
    }

    /** {@inheritDoc} */
    @Override
    public Result<OrderSearchDTO> searchUserOrders(Long userId, String productKeyword,
                                                   String dateFrom, String dateTo,
                                                   Integer status, Integer limit) {
        if (userId == null) {
            return Result.error("userId 不能为空");
        }
        LocalDate from;
        LocalDate to;
        try {
            from = IsoDateUtils.parseDate(dateFrom, "dateFrom");
            to = IsoDateUtils.parseDate(dateTo, "dateTo");
        } catch (DateTimeParseException e) {
            return Result.error("日期格式应为 yyyy-MM-dd,收到:" + e.getParsedString());
        }
        return Result.success(toSearchDTO(orderService.searchUserOrders(userId, productKeyword, from, to, status, limit)));
    }

    /**
     * OrderVO → OrderDetailDTO。
     *
     * <p><b>时间字段必须手写 set</b>:{@link BeanConvertUtils} 底层是 Spring
     * {@code BeanUtils.copyProperties},遇到 {@code LocalDateTime → String} 会静默跳过
     * (不抛异常、值为 null),所以不能整对象 convert 了事。其它同名同类型的字段仍走 convert。</p>
     */
    private static OrderDetailDTO toDetailDTO(OrderVO vo) {
        if (vo == null) {
            return null;
        }
        OrderDetailDTO dto = new OrderDetailDTO();
        dto.setId(vo.getId());
        dto.setOrderNo(vo.getOrderNo());
        dto.setUserId(vo.getUserId());
        dto.setTotalAmount(vo.getTotalAmount());
        dto.setStatus(vo.getStatus());
        dto.setPayTime(IsoDateUtils.formatDateTime(vo.getPayTime()));
        dto.setCreateTime(IsoDateUtils.formatDateTime(vo.getCreateTime()));

        List<OrderItem> items = vo.getItems();
        List<OrderItemDTO> itemDTOs = new ArrayList<>();
        if (items != null) {
            // 逐个转:OrderItem 的字段与 OrderItemDTO 同名同类型(且无时间字段),convert 是安全的。
            // 但不能用 convertList(items, OrderItemDTO.class) 之后再整体赋给 List<OrderDetailDTO> 之外的
            // 泛型——泛型擦除下的错误强转要到消费端反序列化才炸,报错还指向 Dubbo 序列化,极难定位。
            for (OrderItem item : items) {
                itemDTOs.add(BeanConvertUtils.convert(item, OrderItemDTO.class));
            }
        }
        dto.setItems(itemDTOs);
        return dto;
    }

    /** OrderSearchVO → OrderSearchDTO;{@code orders} 逐个转,理由同 {@link #toDetailDTO}。 */
    private static OrderSearchDTO toSearchDTO(OrderSearchVO vo) {
        if (vo == null) {
            return null;
        }
        OrderSearchDTO dto = new OrderSearchDTO();
        dto.setTotal(vo.getTotal());
        dto.setTotalAmount(vo.getTotalAmount());
        List<OrderDetailDTO> orders = new ArrayList<>();
        if (vo.getOrders() != null) {
            for (OrderVO order : vo.getOrders()) {
                orders.add(toDetailDTO(order));
            }
        }
        dto.setOrders(orders);
        return dto;
    }
}

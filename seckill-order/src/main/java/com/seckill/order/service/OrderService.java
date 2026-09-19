package com.seckill.order.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.seckill.common.core.Result;
import com.seckill.order.entity.Order;
import com.seckill.order.vo.OrderSearchVO;
import com.seckill.order.vo.OrderVO;

import java.util.List;
import java.util.Map;

/**
 * 订单服务接口
 * 定义订单相关的业务操作
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 订单业务接口
 */
public interface OrderService extends IService<Order> {

    /**
     * description TODO: 创建普通商品订单
     *
     * @param userId
     *            用户ID
     * @param productId
     *            商品ID
     * @param count
     *            购买数量
     * @return 创建的订单
     * @throws Exception
     *             创建异常
     */
    OrderVO createOrder(Long userId, Long productId, Integer count);

    /**
     * description TODO: 创建秒杀订单
     *
     * @param userId
     *            用户ID
     * @param productId
     *            商品ID
     * @param count
     *            购买数量
     * @return 包含订单信息的Result
     */
    Result<OrderVO> createSeckillOrder(Long userId, Long productId, Integer count);

    /**
     * description TODO: 从购物车创建订单
     *
     * @param userId
     *            用户ID
     * @param rawLines
     *            购物车商品列表
     * @return 包含订单信息的Result
     */
    Result createFromCart(Long userId, List<Map<String, Object>> rawLines);

    /**
     * description TODO: 取消订单，归还Redis和DB库存
     *
     * @param orderId
     *            订单ID
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    Result cancelOrder(Long orderId, Long userId);

    /**
     * description TODO: 取消订单（仅归还Redis库存）
     *
     * @param orderId
     *            订单ID
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    Result cancelRedisOrder(Long orderId, Long userId);

    /**
     * description TODO: 系统自动取消超时订单（无需权限校验）
     *
     * @param orderId
     *            订单ID
     * @return 操作结果
     */
    Result autoCancelOrder(Long orderId);

    /**
     * description TODO: 订单支付
     *
     * @param orderId
     *            订单ID
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    Result payOrder(Long orderId, Long userId);

    /**
     * description TODO: 根据订单号查询订单（内部服务调用）
     *
     * @param orderNo
     *            订单号
     * @return 包含订单信息的Result
     */
    Result getOrderByOrderNoInternal(String orderNo);

    /**
     * description TODO: 库存不足时取消订单
     *
     * @param orderNo
     *            订单号
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    Result cancelOrderByStock(String orderNo, Long userId);

    /**
     * description TODO: 根据订单号查询订单
     *
     * @param orderNo
     *            订单号
     * @param userId
     *            用户ID（用于权限校验）
     * @return 包含订单信息的Result
     */
    Result getOrderByOrderNo(String orderNo, Long userId);

    /**
     * description TODO: 根据订单ID查询订单详情
     *
     * @param orderId
     *            订单ID
     * @param userId
     *            用户ID（用于权限校验）
     * @return 包含订单详情的Result
     */
    Result<OrderVO> getOrderById(Long orderId, Long userId);

    /**
     * description TODO: 获取用户订单列表
     *
     * @param userId
     *            用户ID
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @param status
     *            订单状态
     * @return 包含订单列表的Result
     */
    Result<com.baomidou.mybatisplus.core.metadata.IPage<OrderVO>> getMyOrders(Long userId, Integer page, Integer size,
                                                                              Integer status);

    /**
     * description TODO: 确认收货
     *
     * @param orderId
     *            订单ID
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    Result confirmReceive(Long orderId, Long userId);

    /**
     * description TODO: 删除订单
     *
     * @param orderId
     *            订单ID
     * @return 操作结果
     */
    Result deleteOrder(Long orderId);

    /**
     * description TODO: 获取订单统计信息
     *
     * @param userId
     *            用户ID
     * @return 包含统计信息的Result
     */
    Result getOrderStats(Long userId);

    /**
     * description TODO: 根据订单号确认订单（内部使用）
     *
     * @param orderId
     *            订单ID
     * @return 操作结果
     */
    Result confirmOrder(Long orderId);

    /**
     * 异步落库：根据事务参数与已生成的订单主表 ID 插入 order_item（由 MQ 消费者或同步降级调用，幂等）
     */
    void insertOrderItemsFromAsyncMessage(com.seckill.common.dto.OrderCreateTxArg arg, Long orderId);

    /**
     * description TODO: 事务监听器调用：归还Redis库存
     *
     * @param arg
     *            事务参数
     */
    void returnRedisStockForTx(com.seckill.common.dto.OrderCreateTxArg arg);

    /**
     * description TODO: 检查订单号是否存在
     *
     * @param orderNo
     *            订单号
     * @return true-存在，false-不存在
     */
    boolean existsByOrderNo(String orderNo);

    /**
     * description TODO: 分页查询管理员订单列表
     *
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @param status
     *            订单状态
     * @return 分页订单列表
     */
    com.baomidou.mybatisplus.core.metadata.IPage<OrderVO> pageAdminOrders(Integer page, Integer size, Integer status);

    /**
     * description TODO: 根据ID获取订单VO
     *
     * @param id
     *            订单ID
     * @return 订单VO
     */
    OrderVO getOrderVoById(Long id);

    /**
     * 按订单号查询完整订单详情(含 order_item 明细),供客服/外部演示只读调用;不存在返回 null。
     *
     * @param orderNo
     *            订单号
     * @param userId
     *            归属校验:非空时只返回属于该用户的订单,不属于则返回 null(不传则不校验)
     * @return 订单VO(含明细)或 null
     */
    OrderVO getDetailByOrderNo(String orderNo, Long userId);

    /**
     * description TODO: 按用户检索订单(客服机器人只读调用)：支持商品名模糊、下单时间区间、状态过滤。
     * 全部条件可空,空则不加该条件;结果与统计口径一致(金额合计排除已取消)。
     *
     * @param userId
     *            用户ID(必填;为空返回空结果)
     * @param productKeyword
     *            商品名称关键词(模糊匹配 order_item.product_name;可空)
     * @param dateFrom
     *            下单时间起(含当天 00:00:00;可空)
     * @param dateTo
     *            下单时间止(含当天 23:59:59;可空)
     * @param status
     *            订单状态(可空)
     * @param limit
     *            最多返回几条订单(默认 10、上限 20)
     * @return 检索结果(总数 + 金额合计 + 订单明细列表)
     */
    OrderSearchVO searchUserOrders(Long userId, String productKeyword, java.time.LocalDate dateFrom,
                                   java.time.LocalDate dateTo, Integer status, Integer limit);
}

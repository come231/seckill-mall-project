package com.seckill.order.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.seckill.common.constant.RedisConstant;
import com.seckill.common.constant.RocketMqConstant;
import com.seckill.common.core.Result;
import com.seckill.common.dto.OrderCreateTxArg;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.dto.ProductSalesDelta;
import com.seckill.common.exception.ServiceException;
import com.seckill.common.util.BeanConvertUtils;
import com.seckill.common.util.IdUtil;
import com.seckill.order.entity.Order;
import com.seckill.order.entity.OrderItem;
import com.seckill.rpc.api.product.ProductRpcService;
import com.seckill.rpc.api.stock.StockRpcService;
import org.apache.dubbo.config.annotation.DubboReference;
import com.seckill.order.mapper.OrderItemMapper;
import com.seckill.order.timeout.OrderTimeoutScheduler;
import com.seckill.order.mapper.OrderMapper;
import com.seckill.order.service.OrderService;
import com.seckill.order.vo.OrderSearchVO;
import com.seckill.order.vo.OrderVO;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.LocalTransactionState;
import org.apache.rocketmq.client.producer.TransactionSendResult;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 订单服务实现类
 * 处理订单创建、支付、取消等核心业务
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 订单业务实现类
 */
@Slf4j
@Service
public class OrderServiceImpl extends ServiceImpl<OrderMapper, Order> implements OrderService {

    /** 客服检索订单:默认返回条数。 */
    private static final int DEFAULT_SEARCH_LIMIT = 10;

    /** 客服检索订单:单次返回条数上限(防止模型传个大数把上下文撑爆)。 */
    private static final int MAX_SEARCH_LIMIT = 20;

    /** 原子归还 Redis 预扣库存的 Lua 脚本（独立实例，避免并发修改 location）。 */
    private static final DefaultRedisScript<Long> ROLLBACK_STOCK_SCRIPT;

    static {
        ROLLBACK_STOCK_SCRIPT = new DefaultRedisScript<>();
        ROLLBACK_STOCK_SCRIPT.setLocation(new ClassPathResource("lua/rollbackStock.lua"));
        ROLLBACK_STOCK_SCRIPT.setResultType(Long.class);
    }

    @DubboReference
    private ProductRpcService productRpcService;

    @Autowired
    private RocketMQTemplate rocketMQTemplate;

    @DubboReference
    private StockRpcService stockRpcService;

    @Autowired
    private OrderItemMapper orderItemMapper;

    @Autowired
    private OrderTimeoutScheduler orderTimeoutScheduler;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    private TransactionTemplate transactionTemplate;

    @Autowired
    public void setPlatformTransactionManager(PlatformTransactionManager transactionManager) {
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * description TODO: 创建秒杀订单（核心流程）
     * 流程：Redis预扣库存 -> 发送事务消息 -> 本地事务落库
     *
     * @param userId
     *            用户ID
     * @param productId
     *            商品ID
     * @param count
     *            购买数量
     * @return 包含订单信息的Result
     */
    @Override
    public Result<OrderVO> createSeckillOrder(Long userId, Long productId, Integer count) {
        // 参数校验
        if (userId == null) {
            throw new ServiceException("用户未登录");
        }
        if (productId == null) {
            throw new ServiceException("商品不存在");
        }
        if (count == null || count <= 0) {
            throw new ServiceException("购买商品数量不能小于0");
        }

        // 查询商品信息
        Result<ProductDTO> productRes = productRpcService.getById(productId);
        if (productRes == null || productRes.getCode() != 200 || productRes.getData() == null) {
            throw new ServiceException("商品不存在");
        }
        ProductDTO product = productRes.getData();

        // 秒杀商品预扣减Redis库存
        Result redisDeductResult = stockRpcService.deductStockFromRedis(productId, count);
        if (redisDeductResult == null || redisDeductResult.getCode() != 200) {
            log.info("库存预扣减失败");
            throw new ServiceException("库存预扣减失败");
        }
        log.info("库存预扣减成功");

        // 生成订单号
        String orderNo = IdUtil.getOrderNo();

        // 计算订单金额（使用秒杀价）
        BigDecimal unitPrice = product.getSeckillPrice() != null
                        ? product.getSeckillPrice()
                        : product.getPrice();
        BigDecimal totalAmount = unitPrice.multiply(BigDecimal.valueOf(count));

        // 半消息发往库存 Topic：提交后由 StockConsumer 异步扣减数据库库存（与购物车下单一致）
        // 第三参仍为 OrderCreateTxArg，供 OrderTransactionListener 本地事务落库
        OrderCreateTxArg txArg = OrderCreateTxArg.single(orderNo, userId, productId, count, product);
        Map<String, Object> stockMsgMap = new HashMap<>();
        stockMsgMap.put("orderNo", orderNo);
        stockMsgMap.put("userId", userId);
        stockMsgMap.put("productId", productId);
        stockMsgMap.put("num", count);
        stockMsgMap.put("action", "sync_stock");
        stockMsgMap.put("bizType", "SECKILL");
        Message<Map<String, Object>> message = MessageBuilder.withPayload(stockMsgMap)
                        .setHeader("orderNo", orderNo)
                        .build();
        boolean transactionResultReceived = false;
        try {
            TransactionSendResult sendResult = rocketMQTemplate.sendMessageInTransaction(
                            RocketMqConstant.STOCK_DEDUCT_TOPIC, message, txArg);
            transactionResultReceived = sendResult != null;
            if (sendResult == null
                            || sendResult.getLocalTransactionState() != LocalTransactionState.COMMIT_MESSAGE) {
                log.warn(
                                "事务消息未提交(秒杀单) orderNo={} state={}",
                                orderNo,
                                sendResult != null ? sendResult.getLocalTransactionState() : null);
                throw new ServiceException("订单创建失败，请稍后再试");
            }
        }catch (Exception e) {
            // If sending failed before the local transaction ran, its listener never had a chance
            // to compensate the Redis pre-deduction. A persisted order means the local transaction
            // did run, so returning stock here would create excess sellable inventory.
            if (!transactionResultReceived && !existsByOrderNo(orderNo)) {
                returnRedisStockForTx(txArg);
            }
            log.error("发送订单事务消息失败(秒杀单) orderNo={}", orderNo, e);
            throw new ServiceException("订单创建失败，请稍后再试");
        }

        // 封装返回结果
        OrderVO orderVo = new OrderVO();
        orderVo.setOrderNo(orderNo);
        orderVo.setUserId(userId);
        orderVo.setTotalAmount(totalAmount);
        orderVo.setStatus(0);
        orderVo.setPayTime(null);

        return Result.success(orderVo);
    }

    /**
     * description TODO: 从购物车创建订单
     *
     * @param userId
     *            用户ID
     * @param rawLines
     *            购物车商品列表
     * @return 包含订单信息的Result
     */
    @Override
    public Result createFromCart(Long userId, List<Map<String, Object>> rawLines) {
        if (userId == null) {
            throw new ServiceException("用户未登录，请先登录");
        }
        if (rawLines == null || rawLines.isEmpty()) {
            throw new ServiceException("请选择要结算的商品");
        }

        // 合并相同商品数量
        LinkedHashMap<Long, Integer> merged = new LinkedHashMap<>();
        for (Map<String, Object> line : rawLines) {
            Long productId = Long.valueOf(line.get("productId").toString());
            Integer num = Integer.valueOf(line.get("num").toString());
            if (num <= 0) {
                throw new ServiceException("购买数量必须大于0");
            }
            merged.merge(productId, num, Integer::sum);
        }

        // 查询商品信息
        Map<Long, ProductDTO> productMap = new HashMap<>();
        for (Long productId : merged.keySet()) {
            Result<ProductDTO> productRes = productRpcService.getById(productId);
            if (productRes == null || productRes.getCode() != 200 || productRes.getData() == null) {
                throw new ServiceException("商品不存在");
            }
            productMap.put(productId, productRes.getData());
        }

        String orderNo = IdUtil.getOrderNo();
        // 订单商品列表
        List<Map<String, Object>> stockItems = new ArrayList<>();
        BigDecimal totalAmount = BigDecimal.ZERO;

        // Redis预扣库存：记录已扣列表，第 N 件失败时逆序调用 rollbackStock.lua 归还前 N-1 件
        List<Map.Entry<Long, Integer>> deducted = new ArrayList<>();
        for (Map.Entry<Long, Integer> e : merged.entrySet()) {
            Long productId = e.getKey();
            Integer num = e.getValue();
            Result redisDeductResult;
            try {
                redisDeductResult = stockRpcService.deductStockFromRedis(productId, num);
            } catch (RuntimeException ex) {
                log.error("购物车预扣库存异常，开始逆序回滚已扣库存 orderNo={} productId={} num={}", orderNo, productId, num, ex);
                rollbackDeductedRedisStock(deducted, orderNo);
                throw new ServiceException("库存扣减失败");
            }
            if (redisDeductResult == null || redisDeductResult.getCode() != 200) {
                log.warn("购物车预扣库存失败，开始逆序回滚已扣库存 orderNo={} productId={} num={}", orderNo, productId, num);
                rollbackDeductedRedisStock(deducted, orderNo);
                throw new ServiceException("库存扣减失败");
            }
            deducted.add(e);

            ProductDTO product = productMap.get(productId);
            BigDecimal unitPrice = product.getPrice();
            BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(num));
            totalAmount = totalAmount.add(lineTotal);

            Map<String, Object> stockLine = new HashMap<>();
            stockLine.put("productId", productId);
            stockLine.put("num", num);
            stockItems.add(stockLine);
        }

        OrderCreateTxArg txArg = OrderCreateTxArg.cart(orderNo, userId, merged, productMap, stockItems);
        Order savedOrder;
        try {
            savedOrder = transactionTemplate.execute(status -> {
                try {
                    return saveCartOrderHead(txArg);
                } catch (RuntimeException e) {
                    status.setRollbackOnly();
                    throw e;
                }
            });
        } catch (Exception e) {
            log.error("购物车订单落库失败 orderNo={}", orderNo, e);
            returnRedisStockForTx(txArg);
            throw new ServiceException("订单创建失败，请稍后再试");
        }
        if (savedOrder == null || savedOrder.getId() == null) {
            returnRedisStockForTx(txArg);
            throw new ServiceException("订单创建失败，请稍后再试");
        }

        String snapKey = RedisConstant.ORDER_LINES_SNAPSHOT + orderNo;
        stringRedisTemplate
                        .opsForValue()
                        .set(snapKey, com.alibaba.fastjson.JSON.toJSONString(txArg),
                                        RedisConstant.ORDER_LINES_SNAPSHOT_TTL_DAYS, java.util.concurrent.TimeUnit.DAYS);

        // 订单已落库：发 30 分钟延时消息，未支付则自动取消（与单商品秒杀订单同一规则）
        orderTimeoutScheduler.schedule(orderNo, savedOrder.getId(), userId);

        Map<String, Object> itemMsg = new HashMap<>();
        itemMsg.put("orderId", savedOrder.getId());
        itemMsg.put("orderNo", orderNo);
        itemMsg.put("argJson", com.alibaba.fastjson.JSON.toJSONString(txArg));
        try {
            rocketMQTemplate.syncSend(RocketMqConstant.ORDER_ITEM_TOPIC, MessageBuilder.withPayload(itemMsg).build());
            log.info("购物车订单明细 MQ 已发送 orderNo={}", orderNo);
        } catch (Exception e) {
            log.error("购物车订单明细 MQ 失败，改同步落库 orderNo={}", orderNo, e);
            insertOrderItemsFromAsyncMessage(txArg, savedOrder.getId());
            stringRedisTemplate.delete(snapKey);
        }

        Map<String, Object> batchMsg = new HashMap<>();
        batchMsg.put("bizType", "CART_BATCH");
        batchMsg.put("orderNo", orderNo);
        batchMsg.put("userId", userId);
        batchMsg.put("items", new ArrayList<>(stockItems));
        rocketMQTemplate.convertAndSend(RocketMqConstant.CART_STOCK_DEDUCT_TOPIC, batchMsg);

        Map<String, Object> noticeMap = new HashMap<>();
        noticeMap.put("orderNo", orderNo);
        noticeMap.put("orderId", savedOrder.getId());
        noticeMap.put("userId", userId);
        noticeMap.put("type", "order_created");
        noticeMap.put("source", "CART");
        noticeMap.put("title", "购物车订单已创建");
        noticeMap.put(
                        "content",
                        String.format("您的购物车订单 %s 已生成，共 %d 种商品，请及时支付。", orderNo, merged.size()));
        noticeMap.put("timestamp", System.currentTimeMillis());
        rocketMQTemplate.convertAndSend(RocketMqConstant.ORDER_SUCCESS_TOPIC, noticeMap);
        log.info("购物车订单创建通知已发送(统一一条) orderNo={}", orderNo);



        Map<String, Object> result = new HashMap<>();
        result.put("orderNo", orderNo);
        result.put("orderId", savedOrder.getId());
        result.put("message", "订单创建成功，库存已预留");
        return Result.success(result);
    }

    /** 购物车订单仅写主表（事务内） */
    private Order saveCartOrderHead(OrderCreateTxArg arg) {
        LinkedHashMap<Long, Integer> merged = arg.getMerged();
        Map<Long, ProductDTO> productMap = arg.getProductMap();
        Long userId = arg.getUserId();
        String orderNo = arg.getOrderNo();

        BigDecimal totalAmount = BigDecimal.ZERO;
        for (Map.Entry<Long, Integer> e : merged.entrySet()) {
            ProductDTO product = productMap.get(e.getKey());
            Integer num = e.getValue();
            BigDecimal lineTotal = product.getPrice().multiply(new BigDecimal(num));
            totalAmount = totalAmount.add(lineTotal);
        }

        Order order = new Order();
        order.setOrderNo(orderNo);
        order.setUserId(userId);
        order.setTotalAmount(totalAmount);
        order.setStatus(0);
        order.setPayTime(null);
        order.setCreateTime(LocalDateTime.now());
        order.setUpdateTime(LocalDateTime.now());
        save(order);
        log.info("购物车订单主表落库 orderNo={} orderId={}", orderNo, order.getId());
        return order;
    }

    /**
     * description TODO: 取消订单，归还Redis和DB库存
     *
     * @param orderId
     *            订单ID
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    @Override
    public Result cancelOrder(Long orderId, Long userId) {
        try {
            Order order = this.getById(orderId);
            if (order == null) {
                throw new ServiceException("订单不存在");
            }
            if (!order.getUserId().equals(userId)) {
                throw new ServiceException("无权取消此订单");
            }
            if (order.getStatus() != 0) {
                throw new ServiceException("只有待支付订单才能取消");
            }

            // 先释放库存、成功后才改状态：释放失败则取消失败，用户可重试
            releaseStockForOrder(order);
            order.setStatus(2);
            this.updateById(order);
            return Result.success("订单取消成功");
        } catch (Exception e) {
            log.error("订单取消失败 orderId={}", orderId, e);
            throw new ServiceException("订单取消失败");
        }
    }

    /**
     * description TODO: 系统自动取消超时订单（无需权限校验）
     *
     * @param orderId
     *            订单ID
     * @return 操作结果
     */
    @Override
    public Result autoCancelOrder(Long orderId) {
        try {
            Order order = this.getById(orderId);
            if (order == null) {
                log.info("系统自动取消订单：订单不存在，orderId={}", orderId);
                return Result.error("订单不存在");
            }

            // 只有待支付订单才能取消
            if (order.getStatus() != 0) {
                log.info("系统自动取消订单：订单非待支付状态，无需取消，orderId={}, status={}",
                                orderId, order.getStatus());
                return Result.success("订单状态已变更，无需取消");
            }

            releaseStockForOrder(order);
            order.setStatus(2);
            this.updateById(order);
            log.info("系统自动取消订单成功，orderId={}", orderId);
            return Result.success("订单已自动取消");
        } catch (Exception e) {
            log.error("系统自动取消订单失败 orderId={}", orderId, e);
            return Result.error("订单自动取消失败");
        }
    }

    /**
     * 取消订单前释放库存。必须在订单状态改为已取消<b>之前</b>调用：释放失败则整个取消失败、用户可重试
     * （release 在库存侧是幂等的）。还多少、还不还 DB 由库存侧按"这单扣过没有"决定。
     *
     * <p>订单行优先取 order_item；异步明细尚未落库时，用 Redis 中的下单快照
     * （key={@link RedisConstant#ORDER_LINES_SNAPSHOT} + orderNo）。
     */
    private void releaseStockForOrder(Order order) {
        if (order == null) {
            return;
        }
        String orderNo = order.getOrderNo();
        Map<Long, Integer> lines = new java.util.LinkedHashMap<>();
        List<OrderItem> orderItems = orderItemMapper
                        .selectList(new LambdaQueryWrapper<OrderItem>().eq(OrderItem::getOrderId, order.getId()));
        if (orderItems != null && !orderItems.isEmpty()) {
            for (OrderItem orderItem : orderItems) {
                if (orderItem.getProductId() == null || orderItem.getBuyNum() == null) {
                    continue;
                }
                lines.merge(orderItem.getProductId(), orderItem.getBuyNum(), Integer::sum);
            }
        } else {
            String json = stringRedisTemplate.opsForValue().get(RedisConstant.ORDER_LINES_SNAPSHOT + orderNo);
            if (json != null && !json.isEmpty()) {
                // 快照解析失败直接抛：吞掉会让这单库存永久漏掉
                OrderCreateTxArg arg = com.alibaba.fastjson.JSON.parseObject(json, OrderCreateTxArg.class);
                if (arg.getKind() == OrderCreateTxArg.Kind.SINGLE) {
                    lines.put(arg.getProductId(), arg.getNum());
                } else if (arg.getMerged() != null) {
                    lines.putAll(arg.getMerged());
                }
            }
        }
        if (lines.isEmpty()) {
            log.warn("取消订单时无 order_item 且无行快照，无法释放库存 orderNo={}", orderNo);
            return;
        }
        Result res = stockRpcService.releaseStock(orderNo, lines);
        if (res == null || res.getCode() != 200) {
            throw new ServiceException("释放库存失败，请稍后重试");
        }
        stringRedisTemplate.delete(RedisConstant.ORDER_LINES_SNAPSHOT + orderNo);
    }

    /**
     * description TODO: 订单支付
     *
     * @param orderId
     *            订单ID
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Result payOrder(Long orderId, Long userId) {
        Order order = getById(orderId);
        if (order == null) {
            throw new ServiceException("订单不存在");
        }
        if (!order.getUserId().equals(userId)) {
            throw new ServiceException("无权支付此订单");
        }
        if (order.getStatus() != 0) {
            throw new ServiceException("订单状态异常，无法支付");
        }

        order.setStatus(1);
        order.setPayTime(LocalDateTime.now());
        order.setUpdateTime(LocalDateTime.now());
        updateById(order);

        // 发送支付成功通知
        try {
            Map<String, Object> noticeMap = new HashMap<>();
            noticeMap.put("orderNo", order.getOrderNo());
            noticeMap.put("orderId", orderId);
            noticeMap.put("userId", userId);
            noticeMap.put("title", "订单支付成功");
            noticeMap.put("content", String.format("您的订单 %s 已支付成功，等待商家发货。", order.getOrderNo()));
            noticeMap.put("timestamp", System.currentTimeMillis());

            rocketMQTemplate.convertAndSend(RocketMqConstant.ORDER_PAY_TOPIC, noticeMap);
            log.info("订单支付成功通知已发送，orderNo: {}", order.getOrderNo());
        } catch (Exception e) {
            log.error("发送订单支付成功通知失败", e);
        }

        return Result.success("支付成功");
    }

    /**
     * description TODO: 根据订单号查询订单（内部服务调用）
     *
     * @param orderNo
     *            订单号
     * @return 包含订单信息的Result
     */
    @Override
    public Result getOrderByOrderNoInternal(String orderNo) {
        if (orderNo == null) {
            return Result.error("订单号不能为空");
        }
        Order order = lambdaQuery().eq(Order::getOrderNo, orderNo)
                        .select(Order::getOrderNo, Order::getUserId, Order::getId, Order::getStock, Order::getStatus)
                        .one();
        if (order == null) {
            return Result.error("订单不存在");
        }
        Map<String, Object> data = new HashMap<>();
        data.put("orderId", order.getId());
        data.put("orderNo", order.getOrderNo());
        data.put("userId", order.getUserId());
        data.put("stock", order.getStock());
        data.put("status", order.getStatus());
        return Result.success(data);
    }

    /**
     * 按订单号查询完整订单(含 order_item 明细),供客服/外部演示只读调用;不存在返回 null。
     *
     * @param userId
     *            归属校验:非空时只返回属于该用户的订单,不属于返回 null(不传则不做校验,
     *            兼容库存服务等内部调用方)
     */
    @Override
    public OrderVO getDetailByOrderNo(String orderNo, Long userId) {
        if (orderNo == null || orderNo.isBlank()) {
            return null;
        }
        Order order = lambdaQuery().eq(Order::getOrderNo, orderNo.trim()).last("LIMIT 1").one();
        if (order == null) {
            return null;
        }
        if (userId != null && !userId.equals(order.getUserId())) {
            log.warn("订单归属校验不通过，拒绝返回明细 orderNo={} 请求方userId={}", orderNo, userId);
            return null;
        }
        return toOrderVO(order);
    }

    /**
     * 按用户检索订单(客服机器人只读调用)。
     *
     * <p>统计(total/totalAmount)与列表(orders)用<b>同一套筛选条件</b>,只是各建一个 wrapper——
     * LambdaQueryWrapper 是可变对象,复用会把 select/last 泄漏进另一条 SQL。</p>
     */
    @Override
    public OrderSearchVO searchUserOrders(Long userId, String productKeyword, LocalDate dateFrom,
                                          LocalDate dateTo, Integer status, Integer limit) {
        if (userId == null) {
            // 未识别到用户:让上层话术去引导登录,这里不抛异常
            return OrderSearchVO.empty();
        }
        String keyword = productKeyword == null ? null : productKeyword.trim();
        int size = (limit == null || limit < 1) ? DEFAULT_SEARCH_LIMIT : Math.min(limit, MAX_SEARCH_LIMIT);

        OrderSearchVO vo = new OrderSearchVO();

        // 1) 统计:命中总单数 + 未取消订单金额合计。
        //    只取两列在内存里汇总,而不是另写一条 SUM SQL —— 换来的是「统计与列表口径零漂移」:
        //    两者共用同一个 applySearchConditions,不可能出现两套 where 写歪。
        //    代价是多读几行两列数据,而本接口范围是「单个用户的订单」,量级可忽略。
        LambdaQueryWrapper<Order> statWrapper = new LambdaQueryWrapper<>();
        applySearchConditions(statWrapper, userId, keyword, dateFrom, dateTo, status);
        statWrapper.select(Order::getTotalAmount, Order::getStatus);
        List<Order> matched = list(statWrapper);
        if (matched != null) {
            vo.setTotal(matched.size());
            BigDecimal amount = BigDecimal.ZERO;
            for (Order m : matched) {
                if (OrderSearchVO.countedInAmount(m.getStatus()) && m.getTotalAmount() != null) {
                    amount = amount.add(m.getTotalAmount());
                }
            }
            vo.setTotalAmount(amount);
        }

        // 2) 列表:同样条件 + 下单时间倒序 + LIMIT
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        applySearchConditions(wrapper, userId, keyword, dateFrom, dateTo, status);
        wrapper.orderByDesc(Order::getCreateTime).orderByDesc(Order::getId).last("LIMIT " + size);
        List<Order> orders = list(wrapper);
        if (orders == null || orders.isEmpty()) {
            return vo;
        }

        // 明细批量装配(与 getMyOrders 同一套写法):一次 in 查询再按 orderId 分组
        List<Long> orderIds = orders.stream().map(Order::getId).collect(Collectors.toList());
        Map<Long, List<OrderItem>> itemsByOrderId = orderItemMapper
                .selectList(new LambdaQueryWrapper<OrderItem>().in(OrderItem::getOrderId, orderIds))
                .stream().collect(Collectors.groupingBy(OrderItem::getOrderId));

        List<OrderVO> vos = new ArrayList<>(orders.size());
        for (Order order : orders) {
            OrderVO orderVO = BeanConvertUtils.convert(order, OrderVO.class);
            orderVO.setItems(itemsByOrderId.getOrDefault(order.getId(), Collections.emptyList()));
            vos.add(orderVO);
        }
        vo.setOrders(vos);
        return vo;
    }

    /**
     * 把「按用户检索订单」的筛选条件灌进 wrapper(统计与列表共用,保证口径一致)。
     *
     * <p>商品名走 order_item 的<b>参数化子查询</b>而不是「先查 orderId 列表再 in(...)」:
     * 前者没有条数上限(不会少算 total),也不会踩 MyBatis-Plus 把空集合拼成 {@code IN ()} 触发 MySQL 1064。
     * {@code apply} 里的 {0}/{1} 是绑定参数,不是字符串拼接。</p>
     */
    private void applySearchConditions(LambdaQueryWrapper<Order> wrapper, Long userId, String keyword,
                                       LocalDate dateFrom, LocalDate dateTo, Integer status) {
        wrapper.eq(Order::getUserId, userId);
        if (status != null) {
            wrapper.eq(Order::getStatus, status);
        }
        if (dateFrom != null) {
            wrapper.ge(Order::getCreateTime, dateFrom.atStartOfDay());
        }
        if (dateTo != null) {
            // 用「< 次日零点」而非「<= 当日 23:59:59」:列精度将来提到毫秒也不会漏当天最后一段
            wrapper.lt(Order::getCreateTime, dateTo.plusDays(1).atStartOfDay());
        }
        if (keyword != null && !keyword.isEmpty()) {
            wrapper.apply("id IN (SELECT order_id FROM order_item WHERE user_id = {0} "
                    + "AND product_name LIKE CONCAT('%', {1}, '%'))", userId, keyword);
        }
    }


    /**
     * 消费者扣 DB 失败时由库存服务回调：仅关单，不调用 releaseStock
     * （此时 DB 未扣减成功；Redis 预扣已由库存侧 StockReservation 在补偿时逐行加回。）
     */
    @Override
    public Result cancelOrderByStock(String orderNo, Long userId) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Order::getOrderNo, orderNo);
        if (userId != null) {
            wrapper.eq(Order::getUserId, userId);
        }
        Order order = getOne(wrapper);

        if (order == null) {
            return Result.error("订单不存在");
        }

        if (order.getStatus() != 0) {
            return Result.success("订单状态已变更，无需取消");
        }

        order.setStatus(2);
        updateById(order);
        log.info("订单因库存不足已取消 orderNo={}", orderNo);
        return Result.success("订单已取消（库存不足）");
    }

    /**
     * description TODO: 根据订单号查询订单
     *
     * @param orderNo
     *            订单号
     * @param userId
     *            用户ID（用于权限校验）
     * @return 包含订单信息的Result
     */
    @Override
    public Result getOrderByOrderNo(String orderNo, Long userId) {
        if (orderNo == null) {
            throw new ServiceException("订单号不能为空");
        }
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Order::getOrderNo, orderNo);
        if (userId != null) {
            wrapper.eq(Order::getUserId, userId);
        }
        Order order = getOne(wrapper);

        if (order == null) {
            throw new ServiceException("订单不存在");
        }

        Map<String, Object> result = new HashMap<>();
        result.put("orderId", order.getId());
        result.put("orderNo", order.getOrderNo());
        result.put("status", order.getStatus());
        return Result.success(result);
    }

    /**
     * description TODO: 根据订单ID查询订单详情
     *
     * @param orderId
     *            订单ID
     * @param userId
     *            用户ID（用于权限校验）
     * @return 包含订单详情的Result
     */
    @Override
    public Result getOrderById(Long orderId, Long userId) {
        Order order = getById(orderId);
        if (order == null) {
            throw new ServiceException("订单不存在");
        }
        if (!order.getUserId().equals(userId)) {
            throw new ServiceException("无权查看此订单");
        }
        return Result.success(toOrderVO(order));
    }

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
    @Override
    public Result getMyOrders(Long userId, Integer page, Integer size, Integer status) {
        Page<Order> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Order::getUserId, userId);
        if (status != null) {
            wrapper.eq(Order::getStatus, status);
        }
        wrapper.orderByDesc(Order::getCreateTime);
        Page<Order> orderPage = page(pageParam, wrapper);

        IPage<OrderVO> voPage = BeanConvertUtils.convertPage(orderPage, OrderVO.class);
        List<Order> orderRecords = orderPage.getRecords();
        if (orderRecords != null && !orderRecords.isEmpty()) {
            List<Long> orderIds = orderRecords.stream().map(Order::getId).collect(Collectors.toList());
            List<OrderItem> allItems = orderItemMapper
                            .selectList(new LambdaQueryWrapper<OrderItem>().in(OrderItem::getOrderId, orderIds));
            Map<Long, List<OrderItem>> itemsByOrderId = allItems.stream()
                            .collect(Collectors.groupingBy(OrderItem::getOrderId));
            for (OrderVO rec : voPage.getRecords()) {
                rec.setItems(itemsByOrderId.getOrDefault(rec.getId(), Collections.emptyList()));
            }
        }
        return Result.success(voPage);
    }

    /**
     * description TODO: 确认收货
     *
     * @param orderId
     *            订单ID
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    @Override
    public Result confirmReceive(Long orderId, Long userId) {
        Order order = getById(orderId);
        if (order == null) {
            return Result.error("订单不存在");
        }
        if (userId != null && !order.getUserId().equals(userId)) {
            return Result.error("无权操作此订单");
        }
        if (order.getStatus() != 1) {
            return Result.error("只有已支付的订单才能确认收货");
        }
        List<OrderItem> items = orderItemMapper
                        .selectList(new LambdaQueryWrapper<OrderItem>().eq(OrderItem::getOrderId, orderId));
        if (items != null && !items.isEmpty()) {
            List<ProductSalesDelta> deltas = new ArrayList<>();
            for (OrderItem oi : items) {
                if (oi.getProductId() == null) {
                    continue;
                }
                int n = oi.getBuyNum() != null ? oi.getBuyNum() : 0;
                if (n <= 0) {
                    continue;
                }
                ProductSalesDelta d = new ProductSalesDelta();
                d.setProductId(oi.getProductId());
                d.setNum(n);
                deltas.add(d);
            }
            if (!deltas.isEmpty()) {
                Result salesRes = productRpcService.applySalesDeltasForConfirmOrder(deltas);
                if (salesRes == null || salesRes.getCode() != 200) {
                    String msg = salesRes != null && salesRes.getMsg() != null ? salesRes.getMsg() : "更新商品销量失败";
                    return Result.error(msg);
                }
            }
        }
        order.setStatus(3);
        order.setUpdateTime(LocalDateTime.now());
        updateById(order);
        return Result.success("确认收货成功");
    }

    /**
     * description TODO: 获取订单统计信息
     *
     * @param userId
     *            用户ID
     * @return 包含统计信息的Result
     */
    @Override
    public Result getOrderStats(Long userId) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Order::getUserId, userId);

        Map<String, Long> stats = new HashMap<>();

        // 待支付(0)
        LambdaQueryWrapper<Order> pendingWrapper = new LambdaQueryWrapper<>();
        pendingWrapper.eq(Order::getUserId, userId).eq(Order::getStatus, 0);
        stats.put("pending", count(pendingWrapper));

        // 待收货(已支付未确认)
        LambdaQueryWrapper<Order> shippedWrapper = new LambdaQueryWrapper<>();
        shippedWrapper.eq(Order::getUserId, userId).eq(Order::getStatus, 1);
        stats.put("shipped", count(shippedWrapper));

        // 已完成
        LambdaQueryWrapper<Order> completedWrapper = new LambdaQueryWrapper<>();
        completedWrapper.eq(Order::getUserId, userId).eq(Order::getStatus, 3);
        stats.put("completed", count(completedWrapper));

        // 已取消
        LambdaQueryWrapper<Order> cancelledWrapper = new LambdaQueryWrapper<>();
        cancelledWrapper.eq(Order::getUserId, userId).eq(Order::getStatus, 2);
        stats.put("cancelled", count(cancelledWrapper));

        // 全部订单
        stats.put("total", count(wrapper));

        return Result.success(stats);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void insertOrderItemsFromAsyncMessage(OrderCreateTxArg arg, Long orderId) {
        if (arg == null || orderId == null) {
            return;
        }
        if (arg.getOrderNo() == null) {
            return;
        }
        if (arg.getKind() == OrderCreateTxArg.Kind.SINGLE) {
            insertSingleOrderItems(arg, orderId);
        } else {
            insertCartOrderItems(arg, orderId);
        }
    }

    private void insertSingleOrderItems(OrderCreateTxArg arg, Long orderId) {
        ProductDTO product = arg.getProduct();
        Long productId = arg.getProductId();
        Integer num = arg.getNum();
        Long userId = arg.getUserId();
        String orderNo = arg.getOrderNo();
        if (product == null || productId == null || num == null) {
            throw new ServiceException("订单明参数无效");
        }
        BigDecimal listPrice = product.getPrice();
        BigDecimal seckillSnap = product.getSeckillPrice() != null ? product.getSeckillPrice() : BigDecimal.ZERO;
        BigDecimal payUnit = product.getSeckillPrice() != null ? product.getSeckillPrice() : listPrice;
        BigDecimal lineTotal = payUnit.multiply(new BigDecimal(num));
        OrderItem orderItem = new OrderItem();
        orderItem.setOrderId(orderId);
        orderItem.setOrderNo(orderNo);
        orderItem.setUserId(userId);
        orderItem.setProductId(productId);
        orderItem.setProductName(product.getProductName());
        orderItem.setProductImage(product.getImage());
        orderItem.setProductPrice(listPrice);
        orderItem.setSeckillPrice(seckillSnap);
        orderItem.setBuyNum(num);
        orderItem.setTotalAmount(lineTotal);
        orderItem.setCreateTime(LocalDateTime.now());
        orderItemMapper.insert(orderItem);
    }

    private void insertCartOrderItems(OrderCreateTxArg arg, Long orderId) {
        LinkedHashMap<Long, Integer> merged = arg.getMerged();
        Map<Long, ProductDTO> productMap = arg.getProductMap();
        Long userId = arg.getUserId();
        String orderNo = arg.getOrderNo();
        if (merged == null || productMap == null) {
            throw new ServiceException("订单明参数无效");
        }
        for (Map.Entry<Long, Integer> e : merged.entrySet()) {
            ProductDTO product = productMap.get(e.getKey());
            Integer num = e.getValue();
            BigDecimal unitPrice = product.getPrice();
            BigDecimal lineTotal = unitPrice.multiply(new BigDecimal(num));
            BigDecimal seckillSnap = product.getSeckillPrice() != null ? product.getSeckillPrice() : BigDecimal.ZERO;
            OrderItem orderItem = new OrderItem();
            orderItem.setOrderId(orderId);
            orderItem.setOrderNo(orderNo);
            orderItem.setUserId(userId);
            orderItem.setProductId(e.getKey());
            orderItem.setProductName(product.getProductName());
            orderItem.setProductImage(product.getImage());
            orderItem.setProductPrice(unitPrice);
            orderItem.setSeckillPrice(seckillSnap);
            orderItem.setBuyNum(num);
            orderItem.setTotalAmount(lineTotal);
            orderItem.setCreateTime(LocalDateTime.now());
            orderItemMapper.insert(orderItem);
        }
    }

    /**
     * description TODO: 事务监听器调用：归还Redis库存
     *
     * @param arg
     *            事务参数
     */
    @Override
    public void returnRedisStockForTx(OrderCreateTxArg arg) {
        if (arg == null || arg.getKind() == null) {
            return;
        }
        // 事务失败时 DB 库存还没被异步消费者扣减，只能回补 Redis 预扣；
        // 走 releaseStock 会按订单标记判断；这里订单还没有任何库存标记，只能直接回补 Redis 预扣
        if (arg.getKind() == OrderCreateTxArg.Kind.SINGLE) {
            stockRpcService.returnRedisStock(java.util.Collections.singletonMap(arg.getProductId(), arg.getNum()));
        } else if (arg.getMerged() != null) {
            stockRpcService.returnRedisStock(arg.getMerged());
        }
    }

    /**
     * 购物车多商品预扣部分失败时，逆序调用 rollbackStock.lua 归还已成功预扣的 Redis 库存。
     * 单件归还失败仅记录日志并继续归还其余商品，避免库存泄漏。
     */
    private void rollbackDeductedRedisStock(List<Map.Entry<Long, Integer>> deducted, String orderNo) {
        if (deducted == null || deducted.isEmpty()) {
            return;
        }
        for (int i = deducted.size() - 1; i >= 0; i--) {
            Map.Entry<Long, Integer> item = deducted.get(i);
            Long productId = item.getKey();
            Integer num = item.getValue();
            String stockKey = RedisConstant.SECKILL_STOCK + productId;
            try {
                Long res = stringRedisTemplate.execute(
                                ROLLBACK_STOCK_SCRIPT, Collections.singletonList(stockKey), String.valueOf(num));
                if (res == null || res != 1L) {
                    log.warn("购物车预扣回滚 Lua 返回异常结果 orderNo={} productId={} num={} result={}",
                                    orderNo, productId, num, res);
                }
            } catch (Exception ex) {
                log.error("购物车预扣回滚 Lua 执行失败 orderNo={} productId={} num={}", orderNo, productId, num, ex);
            }
        }
    }

    /**
     * description TODO: 检查订单号是否存在
     *
     * @param orderNo
     *            订单号
     * @return true-存在，false-不存在
     */
    @Override
    public boolean existsByOrderNo(String orderNo) {
        if (orderNo == null) {
            return false;
        }
        return lambdaQuery().eq(Order::getOrderNo, orderNo).count() > 0;
    }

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
    @Override
    public IPage<OrderVO> pageAdminOrders(Integer page, Integer size, Integer status) {
        Page<Order> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        if (status != null) {
            wrapper.eq(Order::getStatus, status);
        }
        wrapper.orderByDesc(Order::getCreateTime);
        Page<Order> orderPage = page(pageParam, wrapper);
        return BeanConvertUtils.convertPage(orderPage, OrderVO.class);
    }

    /**
     * description TODO: 根据ID获取订单VO
     *
     * @param id
     *            订单ID
     * @return 订单VO
     */
    @Override
    public OrderVO getOrderVoById(Long id) {
        Order order = getById(id);
        if (order == null) {
            return null;
        }
        return toOrderVO(order);
    }

    /**
     * Entity 转换为 VO
     *
     * @param order
     *            订单实体
     * @return 订单VO
     */
    private OrderVO toOrderVO(Order order) {
        OrderVO vo = BeanConvertUtils.convert(order, OrderVO.class);
        List<OrderItem> items = orderItemMapper.selectList(
                        new LambdaQueryWrapper<OrderItem>().eq(OrderItem::getOrderId, order.getId()));
        vo.setItems(items);
        return vo;
    }
}

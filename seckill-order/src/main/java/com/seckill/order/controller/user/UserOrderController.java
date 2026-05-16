package com.seckill.order.controller.user;

import com.seckill.common.constant.GlobalConstant;
import com.seckill.common.core.Result;
import com.seckill.common.dto.CartOrderRequest;
import com.seckill.common.exception.ServiceException;
import com.seckill.common.util.JwtUtil;
import com.seckill.common.util.RedisUtil;
import com.seckill.common.util.RedissonUtil;
import com.seckill.order.ratelimit.UserQpsLimiter;
import com.seckill.order.entity.Order;
import com.seckill.order.service.OrderService;
import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;

import javax.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 用户订单控制器
 * 处理用户的订单相关操作
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 用户订单控制器
 */
@Slf4j
@RestController
@RequestMapping("/order")
public class UserOrderController {

    @Autowired
    private OrderService orderService;

    @Autowired
    private RestTemplate restTemplate;

    //服务发现
    @Autowired
    DiscoveryClient discoveryClient;

    @Autowired
    private RedissonUtil redissonUtil;
    @Autowired
    private RedisUtil redisUtil;
    @Autowired
    private UserQpsLimiter userQpsLimiter;

    /**
     * description TODO: 创建秒杀订单
     * 用户身份以 Token 为准（防止篡改 URL 中的 userId）
     *
     * @param productId
     *            商品ID
     * @param num
     *            购买数量
     * @param request
     *            HTTP请求
     * @return 订单创建结果
     */
    @GetMapping("/create")
//    HttpServletRequest request,
    public Result create(HttpServletRequest request,@RequestParam Long productId, @RequestParam Integer num) {


         Long userId = getUserIdFromRequest(request);
         if (userId == null) {
             throw new ServiceException("请先登录");
         }
        // 令牌桶限流
        // 每个用户单独限流5QPS
        if (!userQpsLimiter.allowRequest(userId)) {
            throw new RuntimeException("秒杀过于火爆，请稍后再试");
        }
        // 放行执行业务
        //使用redis分布式锁限制用户刷单行为：
        //1分钟内不能重复下单
        String key= GlobalConstant.PRODUCT_BUY+userId+productId;
        try{
            if(redisUtil.hasKey(key)){
                throw new ServiceException("购买过于频繁，请稍后重试");
            }else{
                redissonUtil.tryLock(key, 0,60*1000, TimeUnit.SECONDS);
            }

        } catch (RuntimeException e) {
            throw new ServiceException("服务异常");
        }finally{
            redissonUtil.unlock(key);
        }

        return orderService.createSeckillOrder(userId, productId, num);

    }

    /**
     * description TODO: 购物车结算
     * 合并为多商品订单（多明细）
     *
     * @param body
     *            购物车订单请求
     * @param request
     *            HTTP请求
     * @return 订单创建结果
     */
    @PostMapping("/create/cart")
    public Result createFromCart(@RequestBody CartOrderRequest body, HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        if (userId == null) {
            throw new ServiceException("请先登录");
        }
        if (body == null || body.getLines() == null || body.getLines().isEmpty()) {
            throw new ServiceException("请选择要结算的商品");
        }
        if (!userQpsLimiter.allowRequest(userId)) {
            throw new ServiceException("秒杀过于火爆，请稍后再试");
        }
        // 转换 DTO 为 Map 格式
        java.util.List<java.util.Map<String, Object>> lines = body.getLines().stream()
                        .map(line -> {
                            java.util.Map<String, Object> map = new java.util.HashMap<>();
                            map.put("productId", line.getProductId());
                            map.put("num", line.getNum());
                            return map;
                        })
                        .collect(java.util.stream.Collectors.toList());
        return orderService.createFromCart(userId, lines);
    }

    /**
     * description TODO: 根据订单ID查询订单详情
     *
     * @param orderId
     *            订单ID
     * @param request
     *            HTTP请求
     * @return 订单详情
     */
    @GetMapping("/{id}")
    public Result getOrderById(@PathVariable("id") Long orderId, HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        return orderService.getOrderById(orderId, userId);
    }

    /**
     * description TODO: 获取我的订单列表
     *
     * @param request
     *            HTTP请求
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @param status
     *            订单状态
     * @return 订单列表HttpServletRequest request,
     */
    @GetMapping("/my")
    public Result getMyOrders(HttpServletRequest request,
                    @RequestParam(defaultValue = "1") Integer page,
                    @RequestParam(defaultValue = "10") Integer size,
                    @RequestParam(required = false) Integer status) {
        Long userId = getUserIdFromRequest(request);
        return orderService.getMyOrders(userId, page, size, status);
    }

    /**
     * description TODO: 获取订单统计信息
     *
     * @param request
     *            HTTP请求
     * @return 订单统计
     */
    @GetMapping("/stats")
    public Result getOrderStats(HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        return orderService.getOrderStats(userId);
    }

    /**
     * description TODO: 取消订单
     *
     * @param orderId
     *            订单ID
     * @param request
     *            HTTP请求
     * @return 取消结果
     */
    @PutMapping("/cancel/{id}")
    public Result cancelOrder(@PathVariable("id") Long orderId, HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        return orderService.cancelOrder(orderId, userId);
    }

    /**
     * description TODO: 支付订单
     *
     * @param orderId
     *            订单ID
     * @param request
     *            HTTP请求
     * @return 支付结果
     */
    @PostMapping("/pay/{id}")
    public Result payOrder(@PathVariable("id") Long orderId, HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        return orderService.payOrder(orderId, userId);
    }

    /**
     * description TODO: 确认收货
     *
     * @param orderId
     *            订单ID
     * @param request
     *            HTTP请求
     * @return 确认结果
     */
    @PostMapping("/confirm/{id}")
    public Result confirmOrder(@PathVariable("id") Long orderId, HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        return orderService.confirmReceive(orderId, userId);
    }

    /**
     * description TODO: 根据订单号查询订单状态
     * 用于抢购后轮询订单状态
     *
     * @param orderNo
     *            订单号
     * @param request
     *            HTTP请求
     * @return 订单状态
     */
    @GetMapping("/status/by-order-no")
    public Result getOrderStatusByOrderNo(@RequestParam String orderNo, HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        return orderService.getOrderByOrderNo(orderNo, userId);
    }

    /**
     * description TODO: 查询订单处理状态
     *
     * @param orderId
     *            订单ID
     * @return 处理状态
     */
    @GetMapping("/status")
    public Result<Boolean> status(@RequestParam Long orderId) {
        Order order = orderService.getById(orderId);
        if (order == null) {
            return Result.error("订单不存在");
        }
        if (order.getStatus() == -1) {
            return Result.error("订单未处理");
        }
        return Result.success(true);
    }

    /**
     * 从请求中获取用户ID
     *
     * @param request
     *            HTTP请求
     * @return 用户ID
     */
    private Long getUserIdFromRequest(HttpServletRequest request) {
        String token = request.getHeader("Authorization");
        if (token == null || token.isEmpty()) {
            return null;
        }
        Claims claims = JwtUtil.getClaims(token.replace("Bearer ", ""));
        return JwtUtil.getUserIdFromClaims(claims);
    }
}

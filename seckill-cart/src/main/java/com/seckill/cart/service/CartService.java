package com.seckill.cart.service;

import com.seckill.cart.dto.CartDTO;
import com.seckill.cart.dto.CartImportLineRequest;
import com.seckill.cart.dto.CartItemDTO;
import com.seckill.common.core.Result;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.List;

/**
 * 购物车服务接口
 * 支撑亿级用户、十万级QPS的购物车系统
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/26
 * @description TODO: 购物车服务接口
 */
public interface CartService {

    /**
     * description TODO: 添加商品到购物车
     * 未登录存Cookie，已登录存Redis+异步落库
     *
     * @param userId
     *            用户ID（未登录为null）
     * @param productId
     *            商品ID
     * @param quantity
     *            数量
     * @param request
     *            HTTP请求
     * @param response
     *            HTTP响应
     * @return 操作结果
     */
    Result addToCart(Long userId, Long productId, Integer quantity,
                    HttpServletRequest request, HttpServletResponse response);

    /**
     * description TODO: 修改购物车商品数量（未登录改 Cookie）
     *
     * @param userId
     *            用户ID
     * @param productId
     *            商品ID
     * @param quantity
     *            新数量
     * @param request
     *            HTTP请求
     * @param response
     *            HTTP响应
     * @return 操作结果
     */
    Result updateQuantity(Long userId, Long productId, Integer quantity,
                    HttpServletRequest request, HttpServletResponse response);

    /**
     * description TODO: 删除购物车商品（未登录改 Cookie）
     *
     * @param userId
     *            用户ID
     * @param productId
     *            商品ID
     * @param request
     *            HTTP请求
     * @param response
     *            HTTP响应
     * @return 操作结果
     */
    Result removeFromCart(Long userId, Long productId, HttpServletRequest request, HttpServletResponse response);

    /**
     * description TODO: 批量删除购物车商品（未登录改 Cookie）
     *
     * @param userId
     *            用户ID
     * @param productIds
     *            商品ID列表
     * @param request
     *            HTTP请求
     * @param response
     *            HTTP响应
     * @return 操作结果
     */
    Result batchRemove(Long userId, List<Long> productIds, HttpServletRequest request, HttpServletResponse response);

    /**
     * description TODO: 选中/取消选中商品（未登录改 Cookie）
     *
     * @param userId
     *            用户ID
     * @param productId
     *            商品ID（null表示全选/取消全选）
     * @param selected
     *            是否选中
     * @param request
     *            HTTP请求
     * @param response
     *            HTTP响应
     * @return 操作结果
     */
    Result selectItem(Long userId, Long productId, Boolean selected, HttpServletRequest request,
                    HttpServletResponse response);

    /**
     * description TODO: 获取购物车列表
     * 实时校验价格、库存、上下架状态
     *
     * @param userId
     *            用户ID（未登录从Cookie读取）
     * @param request
     *            HTTP请求
     * @return 购物车数据
     */
    Result<CartDTO> getCart(Long userId, HttpServletRequest request);

    /**
     * description TODO: 获取购物车商品数量
     *
     * @param userId
     *            用户ID
     * @param request
     *            HTTP请求
     * @return 商品数量
     */
    Result<Integer> getCartCount(Long userId, HttpServletRequest request);

    /**
     * description TODO: 清空购物车（未登录清 Cookie）
     *
     * @param userId
     *            用户ID
     * @param request
     *            HTTP请求
     * @param response
     *            HTTP响应
     * @return 操作结果
     */
    Result clearCart(Long userId, HttpServletRequest request, HttpServletResponse response);

    /**
     * description TODO: 登录合并购物车
     * 将Cookie购物车合并到用户购物车
     *
     * @param userId
     *            用户ID
     * @param request
     *            HTTP请求
     * @param response
     *            HTTP响应
     * @return 操作结果
     */
    Result mergeCart(Long userId, HttpServletRequest request, HttpServletResponse response);

    /**
     * description TODO: 获取选中商品列表（用于结算，未登录读 Cookie）
     *
     * @param userId
     *            用户ID
     * @param request
     *            HTTP请求
     * @return 选中商品列表
     */
    Result<List<CartItemDTO>> getSelectedItems(Long userId, HttpServletRequest request);

    /**
     * description TODO: 同步购物车到数据库
     * 定时任务或MQ异步落库
     *
     * @param userId
     *            用户ID
     */
    void syncCartToDb(Long userId);

    /**
     * 已登录：将前端的本机购物车（如 localStorage）行合并到服务端（Redis+MySQL），按商品行累加数量
     */
    Result batchImportFromLocal(Long userId, List<CartImportLineRequest> lines, HttpServletRequest request,
                    HttpServletResponse response);
}

package com.seckill.cart.controller;

import com.seckill.cart.dto.CartDTO;
import com.seckill.cart.dto.CartImportLineRequest;
import com.seckill.cart.dto.CartItemDTO;
import com.seckill.cart.service.CartService;
import com.seckill.common.core.Result;
import com.seckill.common.util.JwtUtil;
import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.List;

/**
 * 购物车控制器
 * 处理购物车相关的HTTP请求
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/26
 * @description TODO: 购物车控制器
 */
@Slf4j
@RestController
@RequestMapping("/cart")
public class CartController {

    @Autowired
    private CartService cartService;

    /**
     * description TODO: 添加商品到购物车
     *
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
    @PostMapping("/add")
    public Result addToCart(@RequestParam Long productId,
                    @RequestParam Integer quantity,
                    HttpServletRequest request,
                    HttpServletResponse response) {
        Long userId = getUserIdFromRequest(request);
        return cartService.addToCart(userId, productId, quantity, request, response);
    }

    /**
     * description TODO: 修改购物车商品数量
     *
     * @param productId
     *            商品ID
     * @param quantity
     *            新数量
     * @param request
     *            HTTP请求
     * @return 操作结果
     */
    @PutMapping("/update/{productId}")
    public Result updateQuantity(@PathVariable Long productId,
                    @RequestParam Integer quantity,
                    HttpServletRequest request,
                    HttpServletResponse response) {
        Long userId = getUserIdFromRequest(request);
        return cartService.updateQuantity(userId, productId, quantity, request, response);
    }

    /**
     * description TODO: 删除购物车商品
     *
     * @param productId
     *            商品ID
     * @param request
     *            HTTP请求
     * @return 操作结果
     */
    @DeleteMapping("/remove/{productId}")
    public Result removeFromCart(@PathVariable Long productId, HttpServletRequest request,
                    HttpServletResponse response) {
        Long userId = getUserIdFromRequest(request);
        return cartService.removeFromCart(userId, productId, request, response);
    }

    /**
     * description TODO: 批量删除购物车商品
     *
     * @param productIds
     *            商品ID列表
     * @param request
     *            HTTP请求
     * @return 操作结果
     */
    @DeleteMapping("/batch-remove")
    public Result batchRemove(@RequestParam List<Long> productIds, HttpServletRequest request,
                    HttpServletResponse response) {
        Long userId = getUserIdFromRequest(request);
        return cartService.batchRemove(userId, productIds, request, response);
    }

    /**
     * description TODO: 选中/取消选中商品
     *
     * @param productId
     *            商品ID（可选，不传则全选/取消全选）
     * @param selected
     *            是否选中
     * @param request
     *            HTTP请求
     * @return 操作结果
     */
    @PutMapping("/select")
    public Result selectItem(@RequestParam(required = false) Long productId,
                    @RequestParam Boolean selected,
                    HttpServletRequest request,
                    HttpServletResponse response) {
        Long userId = getUserIdFromRequest(request);
        return cartService.selectItem(userId, productId, selected, request, response);
    }

    /**
     * description TODO: 获取购物车列表
     *
     * @param request
     *            HTTP请求
     * @return 购物车数据
     */
    @GetMapping("/list")
    public Result<CartDTO> getCart(HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        return cartService.getCart(userId, request);
    }

    /**
     * description TODO: 获取购物车商品数量
     *
     * @param request
     *            HTTP请求
     * @return 商品数量
     */
    @GetMapping("/count")
    public Result<Integer> getCartCount(HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        return cartService.getCartCount(userId, request);
    }

    /**
     * description TODO: 清空购物车
     *
     * @param request
     *            HTTP请求
     * @return 操作结果
     */
    @DeleteMapping("/clear")
    public Result clearCart(HttpServletRequest request, HttpServletResponse response) {
        Long userId = getUserIdFromRequest(request);
        return cartService.clearCart(userId, request, response);
    }

    /**
     * 已登录后合并本机 localStorage/前端缓存中的购物车行（与 Cookie 的 /merge 二选一或一并使用）
     */
    @PostMapping("/batch-import")
    public Result batchImportFromLocal(@RequestBody List<CartImportLineRequest> lines, HttpServletRequest request,
                    HttpServletResponse response) {
        Long userId = getUserIdFromRequest(request);
        if (userId == null) {
            return Result.error("请先登录");
        }
        return cartService.batchImportFromLocal(userId, lines, request, response);
    }

    /**
     * description TODO: 登录合并购物车
     * 将Cookie购物车合并到用户购物车
     *
     * @param request
     *            HTTP请求
     * @param response
     *            HTTP响应
     * @return 操作结果
     */
    @PostMapping("/merge")
    public Result mergeCart(HttpServletRequest request, HttpServletResponse response) {
        Long userId = getUserIdFromRequest(request);
        if (userId == null) {
            return Result.error("请先登录");
        }
        return cartService.mergeCart(userId, request, response);
    }

    /**
     * description TODO: 获取选中商品列表（用于结算）
     *
     * @param request
     *            HTTP请求
     * @return 选中商品列表
     */
    @GetMapping("/selected")
    public Result<List<CartItemDTO>> getSelectedItems(HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        return cartService.getSelectedItems(userId, request);
    }

    /**
     * 从请求中获取用户ID
     *
     * @param request
     *            HTTP请求
     * @return 用户ID（未登录返回null）
     */
    private Long getUserIdFromRequest(HttpServletRequest request) {
        String token = request.getHeader("Authorization");
        if (token == null || token.isEmpty()) {
            return null;
        }
        try {
            token = token.replace("Bearer ", "");
            Claims claims = JwtUtil.getClaims(token);
            return JwtUtil.getUserIdFromClaims(claims);
        } catch (Exception e) {
            return null;
        }
    }
}

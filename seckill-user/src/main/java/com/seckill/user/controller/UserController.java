package com.seckill.user.controller;

import com.seckill.common.core.Result;
import com.seckill.common.dto.LoginDTO;
import com.seckill.common.util.JwtUtil;
import com.seckill.user.entity.User;
import com.seckill.user.service.UserService;
import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import javax.validation.Valid;

/**
 * 用户控制器
 * 处理用户相关请求
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 用户控制器
 */
@Slf4j
@RestController
@RequestMapping("/user")
public class UserController {

    @Autowired
    private UserService userService;

    /**
     * description TODO: 用户注册
     *
     * @param loginDTO
     *            登录DTO
     * @return 注册结果
     */
    @PostMapping("/register")
    public Result register(@RequestBody LoginDTO loginDTO) {
        return userService.register(loginDTO);
    }

    /**
     * description TODO: 用户登录
     *
     * @param loginDTO
     *            登录DTO
     * @return 登录结果（包含token）
     */
    @PostMapping("/login")
    public Result login(@Valid @RequestBody LoginDTO loginDTO) {
        return userService.login(loginDTO);
    }

    /**
     * description TODO: 获取用户信息
     *
     * @param request
     *            HTTP请求
     * @return 用户信息
     */
    @GetMapping("/info")
    public Result getUserInfo(HttpServletRequest request) {
        String token = request.getHeader("Authorization");
        if (token == null || token.isEmpty()) {
            return Result.error("请先登录");
        }

        token = token.replace("Bearer ", "");

        if (JwtUtil.isTokenExpired(token)) {
            return Result.error("登录已过期");
        }

        Claims claims = JwtUtil.getClaims(token);
        Long userId = JwtUtil.getUserIdFromClaims(claims);
        if (userId == null) {
            return Result.error("Token无效");
        }
        return userService.getUserInfo(userId);
    }

    /**
     * description TODO: 修改密码
     *
     * @param request
     *            HTTP请求
     * @param oldPassword
     *            旧密码
     * @param newPassword
     *            新密码
     * @return 操作结果
     */
    @PutMapping("/password")
    public Result updatePassword(
        HttpServletRequest request,
        @RequestParam String oldPassword,
        @RequestParam String newPassword) {
        String token = request.getHeader("Authorization");
        if (token == null || token.isEmpty()) {
            return Result.error("请先登录");
        }
        Claims claims = JwtUtil.getClaims(token.replace("Bearer ", ""));
        Long userId = JwtUtil.getUserIdFromClaims(claims);
        if (userId == null) {
            return Result.error("Token无效");
        }
        return userService.updatePassword(userId, oldPassword, newPassword);
    }

    /**
     * description TODO: 退出登录
     *
     * @param request
     *            HTTP请求
     * @return 操作结果
     */
    @PostMapping("/logout")
    public Result logout(HttpServletRequest request) {
        String token = request.getHeader("Authorization");
        if (token == null || token.isEmpty()) {
            return Result.success("已退出登录");
        }
        return userService.logout(token.replace("Bearer ", ""));
    }

    /**
     * description TODO: 刷新访问令牌
     *
     * @param request
     *            HTTP请求
     * @return 新的访问令牌
     */
    @PostMapping("/refresh")
    public Result refreshToken(HttpServletRequest request) {
        String refreshToken = request.getHeader("X-Refresh-Token");
        if (refreshToken == null || refreshToken.isEmpty()) {
            return Result.error("刷新令牌不能为空");
        }

        return userService.refreshAccessToken(refreshToken);
    }

    /**
     * description TODO: 根据ID查询用户
     *
     * @param id
     *            用户ID
     * @return 用户信息
     */
    @GetMapping("/get/{id}")
    public Result<User> getById(@PathVariable("id") Long id) {
        return Result.success(userService.getById(id));
    }
}

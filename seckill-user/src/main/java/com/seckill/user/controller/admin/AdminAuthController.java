package com.seckill.user.controller.admin;

import com.seckill.common.annotation.OpLog;
import com.seckill.common.core.Result;
import com.seckill.common.util.JwtUtil;
import com.seckill.user.service.SysAdminService;
import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;

/**
 * 管理员认证控制器
 * 处理管理员登录、退出等认证相关请求
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 管理员认证控制器
 */
@Slf4j
@RestController
@RequestMapping("/admin")
public class AdminAuthController {

    @Autowired
    private SysAdminService sysAdminService;

    /**
     * description TODO: 管理员登录
     *
     * @param adminName
     *            管理员账号
     * @param password
     *            密码
     * @return 登录结果（包含token）
     */
    @OpLog(module = "登录", action = "登录", desc = "管理员登录", logParams = false)
    @PostMapping("/login")
    public Result login(@RequestParam String adminName, @RequestParam String password) {
        return sysAdminService.login(adminName, password);
    }

    /**
     * description TODO: 获取管理员信息
     *
     * @param request
     *            HTTP请求
     * @return 管理员信息
     */
    @GetMapping("/info")
    public Result getAdminInfo(HttpServletRequest request) {
        String token = request.getHeader("Authorization");
        if (token == null || token.isEmpty()) {
            return Result.error("请先登录");
        }
        Claims claims = JwtUtil.getClaims(token.replace("Bearer ", ""));
        Long adminId = claims.get("userId", Long.class);
        return sysAdminService.getAdminInfo(adminId);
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
        Long adminId = claims.get("userId", Long.class);
        return sysAdminService.updatePassword(adminId, oldPassword, newPassword);
    }

    /**
     * description TODO: 退出登录
     *
     * @param request
     *            HTTP请求
     * @return 操作结果
     */
    @OpLog(module = "登录", action = "退出", desc = "管理员退出")
    @PostMapping("/logout")
    public Result logout(HttpServletRequest request) {
        String token = request.getHeader("Authorization");
        if (token == null || token.isEmpty()) {
            return Result.success("已退出登录");
        }
        return sysAdminService.logout(token.replace("Bearer ", ""));
    }
}

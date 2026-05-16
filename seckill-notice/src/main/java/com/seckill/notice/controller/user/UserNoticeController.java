package com.seckill.notice.controller.user;

import com.seckill.common.core.Result;
import com.seckill.common.util.JwtUtil;
import com.seckill.notice.service.NoticeService;
import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;

/**
 * 用户通知控制器
 * 处理用户端通知相关请求
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 用户通知控制器
 */
@Slf4j
@RestController
@RequestMapping("/notice")
public class UserNoticeController {

    @Autowired
    private NoticeService noticeService;

    /**
     * description TODO: 获取系统公告列表
     *
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 公告列表
     */
    @GetMapping("/system")
    public Result getSystemNotices(
                    @RequestParam(defaultValue = "1") Integer page,
                    @RequestParam(defaultValue = "10") Integer size) {
        return noticeService.getSystemNotices(page, size);
    }

    /**
     * description TODO: 获取我的通知列表
     *
     * @param request
     *            HTTP请求
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 通知列表
     */
    @GetMapping("/my")
    public Result getMyNotices(
                    HttpServletRequest request,
                    @RequestParam(defaultValue = "1") Integer page,
                    @RequestParam(defaultValue = "10") Integer size) {
        Long userId = getUserIdFromRequest(request);
        return noticeService.getMyNotices(userId, page, size);
    }

    /**
     * description TODO: 获取系统通知未读数量
     *
     * @return 未读数量
     */
    @GetMapping("/unread/system/count")
    public Result getSystemUnreadCount() {

        return Result.success(noticeService.countSystemUnread());
    }

    /**
     * description TODO: 标记通知为已读
     *
     * @param noticeId
     *            通知ID
     * @param request
     *            HTTP请求
     * @return 操作结果
     */
    @PutMapping("/read/{id}")
    public Result markAsRead(@PathVariable("id") Long noticeId, HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        return noticeService.markAsRead(noticeId, userId);
    }

    /**
     * description TODO: 获取未读通知数量
     *
     * @param request
     *            HTTP请求
     * @return 未读数量
     */
    @GetMapping("/unread/count")
    public Result getUnreadCount(HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        return noticeService.getUnreadCount(userId);
    }

    /**
     * description TODO: 标记所有个人通知为已读
     *
     * @param request
     *            HTTP请求
     * @return 操作结果
     */
    @PutMapping("/read/all")
    public Result markAllAsRead(HttpServletRequest request) {
        Long userId = getUserIdFromRequest(request);
        return noticeService.markAllAsRead(userId);
    }

    /**
     * description TODO: 标记所有系统公告为已读
     *
     * @return 操作结果
     */
    @PutMapping("/read/system/all")
    public Result markAllSystemAsRead() {
        return noticeService.markAllSystemAsRead();
    }

    /**
     * 从请求中获取用户ID
     *
     * @param request
     *            HTTP请求
     * @return 用户ID
     */
    private Long getUserIdFromRequest(HttpServletRequest request) {
        String xUserId = request.getHeader("X-User-Id");
        if (xUserId != null && !xUserId.isEmpty()) {
            try {
                return Long.parseLong(xUserId.trim());
            } catch (NumberFormatException ignored) {
                // 继续尝试从 Token 解析
            }
        }
        String token = request.getHeader("Authorization");
        if (token == null || token.isEmpty()) {
            return null;
        }
        try {
            String raw = token.replace("Bearer ", "").trim();
            Claims claims = JwtUtil.getClaims(raw);
            return JwtUtil.getUserIdFromClaims(claims);
        } catch (Exception e) {
            log.warn("解析用户身份失败: {}", e.getMessage());
            return null;
        }
    }
}

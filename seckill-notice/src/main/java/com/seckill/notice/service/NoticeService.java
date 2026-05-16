package com.seckill.notice.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.seckill.common.core.Result;
import com.seckill.notice.entity.Notice;

/**
 * 通知服务接口
 * 定义通知相关的业务操作
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 通知业务接口
 */
public interface NoticeService extends IService<Notice> {

    /**
     * description TODO: 获取系统公告列表
     *
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 公告列表
     */
    Result getSystemNotices(Integer page, Integer size);

    /**
     * description TODO: 获取我的通知列表
     *
     * @param userId
     *            用户ID
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 通知列表
     */
    Result getMyNotices(Long userId, Integer page, Integer size);

    /**
     * description TODO: 统计系统未读公告数
     *
     * @return 未读数量
     */
    long countSystemUnread();

    /**
     * description TODO: 标记通知为已读
     *
     * @param noticeId
     *            通知ID
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    Result markAsRead(Long noticeId, Long userId);

    /**
     * description TODO: 标记所有系统公告为已读
     *
     * @return 操作结果
     */
    Result markAllSystemAsRead();

    /**
     * description TODO: 发送通知
     *
     * @param notice
     *            通知实体
     * @return 操作结果
     */
    Result sendNotice(Notice notice);

    /**
     * description TODO: 获取未读通知数量
     *
     * @param userId
     *            用户ID
     * @return 未读数量
     */
    Result getUnreadCount(Long userId);

    /**
     * description TODO: 标记所有个人通知为已读
     *
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    Result markAllAsRead(Long userId);
}

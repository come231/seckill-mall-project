package com.seckill.notice.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.seckill.common.core.Result;
import com.seckill.common.exception.ServiceException;
import com.seckill.common.util.RedisUtil;
import com.seckill.notice.entity.Notice;
import com.seckill.notice.mapper.NoticeMapper;
import com.seckill.notice.service.NoticeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 通知服务实现类
 * 处理通知查询、发送、标记已读等业务
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 通知业务实现类
 */
@Slf4j
@Service
public class NoticeServiceImpl extends ServiceImpl<NoticeMapper, Notice> implements NoticeService {

    @Autowired
    private RedisUtil redisUtil;

    private static final String UNREAD_COUNT_KEY = "notice:unread:";

    /**
     * description TODO: 获取系统公告列表
     *
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 公告列表
     */
    @Override
    public Result getSystemNotices(Integer page, Integer size) {
        Page<Notice> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<Notice> w = new LambdaQueryWrapper<>();
        w.eq(Notice::getNoticeType, 1).orderByDesc(Notice::getCreateTime);
        return Result.success(page(pageParam, w));
    }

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
    @Override
    public Result getMyNotices(Long userId, Integer page, Integer size) {
        if (userId == null) {
            return Result.success(new Page<>(page, size, 0));
        }
        Page<Notice> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<Notice> w = new LambdaQueryWrapper<>();
        w.eq(Notice::getNoticeType, 2).eq(Notice::getUserId, userId).orderByDesc(Notice::getCreateTime);
        return Result.success(page(pageParam, w));
    }

    /**
     * description TODO: 统计系统未读公告数
     *
     * @return 未读数量
     */
    @Override
    public long countSystemUnread() {
        return lambdaQuery().eq(Notice::getNoticeType, 1).eq(Notice::getIsRead, 0).count();
    }

    /**
     * description TODO: 标记通知为已读
     *
     * @param noticeId
     *            通知ID
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    @Override
    public Result markAsRead(Long noticeId, Long userId) {
        Notice notice = getById(noticeId);
        if (notice == null) {
            throw new ServiceException("通知不存在");
        }
        if (notice.getNoticeType() == 2) {
            if (userId == null || !userId.equals(notice.getUserId())) {
                throw new ServiceException("无权操作");
            }
        }
        if (notice.getIsRead() != null && notice.getIsRead() == 1) {
            return Result.success("无需重复标记");
        }

        notice.setIsRead(1);
        notice.setReadTime(LocalDateTime.now());
        updateById(notice);

        try {
            if (notice.getNoticeType() == 2 && userId != null) {
                redisUtil.delete(UNREAD_COUNT_KEY + userId);
            }
        } catch (Exception e) {
            log.warn("redis更新失败", e);
        }

        return Result.success("标记成功");
    }

    /**
     * description TODO: 标记所有系统公告为已读
     *
     * @return 操作结果
     */
    @Override
    public Result markAllSystemAsRead() {
        List<Notice> unread = lambdaQuery().eq(Notice::getNoticeType, 1).eq(Notice::getIsRead, 0).list();

        if (unread.isEmpty())
            return Result.success("暂无未读");

        LocalDateTime now = LocalDateTime.now();
        for (Notice n : unread) {
            n.setIsRead(1);
            n.setReadTime(now);
        }
        updateBatchById(unread);
        return Result.success("全部已读");
    }

    /**
     * description TODO: 发送通知
     *
     * @param notice
     *            通知实体
     * @return 操作结果
     */
    @Override
    public Result sendNotice(Notice notice) {
        if (notice.getTitle() == null || notice.getTitle().isEmpty())
            throw new ServiceException("标题不能为空");
        if (notice.getContent() == null || notice.getContent().isEmpty())
            throw new ServiceException("内容不能为空");

        if (notice.getNoticeType() == null)
            notice.setNoticeType(1);

        if (notice.getNoticeType() == 1) {
            notice.setUserId(null);
        } else if (notice.getNoticeType() == 2 && notice.getUserId() == null) {
            throw new ServiceException("个人消息必须指定用户");
        }

        if (notice.getAdminId() == null)
            notice.setAdminId(1L);
        notice.setIsRead(0);
        notice.setCreateTime(LocalDateTime.now());
        save(notice);

        try {
            if (notice.getNoticeType() == 2 && notice.getUserId() != null) {
                String key = UNREAD_COUNT_KEY + notice.getUserId();
                redisUtil.set(key, countUnread(notice.getUserId()));
            }
        } catch (Exception e) {
            log.warn("redis更新失败", e);
        }

        return Result.success("发送成功");
    }

    /**
     * 统计用户未读通知数
     *
     * @param userId
     *            用户ID
     * @return 未读数量
     */
    private Long countUnread(Long userId) {
        return lambdaQuery()
                        .eq(Notice::getNoticeType, 2)
                        .eq(Notice::getUserId, userId)
                        .eq(Notice::getIsRead, 0)
                        .count();
    }

    /**
     * description TODO: 获取未读通知数量
     *
     * @param userId
     *            用户ID
     * @return 未读数量
     */
    @Override
    public Result getUnreadCount(Long userId) {
        if (userId == null) {
            return Result.success(0L);
        }
        long count = countUnread(userId);
        try {
            redisUtil.set(UNREAD_COUNT_KEY + userId, String.valueOf(count));
        } catch (Exception e) {
            log.warn("同步个人未读数到 Redis 失败 userId={}", userId, e);
        }
        return Result.success(count);
    }

    /**
     * description TODO: 标记所有个人通知为已读
     *
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    @Override
    public Result markAllAsRead(Long userId) {
        if (userId == null)
            throw new ServiceException("请登录");

        List<Notice> unread = lambdaQuery()
                        .eq(Notice::getNoticeType, 2)
                        .eq(Notice::getUserId, userId)
                        .eq(Notice::getIsRead, 0)
                        .list();

        if (unread.isEmpty())
            return Result.success("暂无未读");

        LocalDateTime now = LocalDateTime.now();
        for (Notice n : unread) {
            n.setIsRead(1);
            n.setReadTime(now);
        }
        updateBatchById(unread);

        try {
            redisUtil.delete(UNREAD_COUNT_KEY + userId);
        } catch (Exception e) {
            log.warn("redis清空失败", e);
        }

        return Result.success("全部已读");
    }
}

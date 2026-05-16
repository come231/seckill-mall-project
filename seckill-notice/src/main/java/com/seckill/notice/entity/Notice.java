package com.seckill.notice.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 系统通知实体类
 * 对应数据库表：sys_notice
 * 支持：系统全局通知 + 个人消息通知 + 已读/未读状态
 */
@Data
@TableName("sys_notice")
public class Notice {

    /**
     * 通知ID（主键自增）
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 通知标题
     */
    private String title;

    /**
     * 通知内容
     */
    private String content;

    /**
     * 通知类型 1-系统全局通知 2-个人消息通知
     */
    private Integer noticeType;

    /**
     * 接收用户ID（系统通知为NULL）
     */
    private Long userId;

    /**
     * 发布管理员ID
     */
    private Long adminId;

    /**
     * 阅读状态 0-未读 1-已读
     */
    private Integer isRead;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 阅读时间
     */
    private LocalDateTime readTime;
}
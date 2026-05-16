package com.seckill.notice.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.seckill.notice.entity.Notice;
import com.seckill.notice.service.NoticeService;
import java.time.LocalDateTime;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * @author 杨
 * @version 1.0
 * @date 2026/4/16 16:48
 * @description TODO: 用于清理冗余的消息通知
 */
@Slf4j
@Component
public class NoticeClearTask {

    @Resource
    private NoticeService noticeService;

    /** 每小时执行一次，清理已读消息 cron: 0 0 0/1 * * ? */
    @Scheduled(cron = "0 0 0/1 * * ?")
    public void clearNotice() {
        log.info("======开始执行【已读消息】清理任务========");
        // 1.计算时间，超过1天的未读消息0
        LocalDateTime expireTime = LocalDateTime.now().minusDays(1);

        // 2.查询条件
        // 状态：已读
        // 读取时间<1天
        LambdaQueryWrapper<Notice> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Notice::getIsRead, 1).le(Notice::getReadTime, expireTime);

        // 批量删除
        boolean success = noticeService.remove(wrapper);

        log.info("======清理完成，删除结果：{}========", success);
    }
}

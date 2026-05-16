package com.seckill.notice.controller.admin;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.seckill.common.core.Result;
import com.seckill.notice.entity.Notice;
import com.seckill.notice.service.NoticeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * 管理员通知控制器
 * 处理管理员后台通知相关请求
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 管理员通知控制器
 */
@Slf4j
@RestController
@RequestMapping("/admin/notice")
public class AdminNoticeController {

    @Autowired
    private NoticeService noticeService;

    /**
     * description TODO: 查询通知列表
     *
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 通知列表
     */
    @GetMapping("/list")
    public Result list(
                    @RequestParam(defaultValue = "1") Integer page,
                    @RequestParam(defaultValue = "10") Integer size) {
        Page<Notice> pageParam = new Page<>(page, size);
        return Result.success(noticeService.page(pageParam));
    }

    /**
     * description TODO: 发送通知
     *
     * @param notice
     *            通知实体
     * @return 操作结果
     */
    @PostMapping("/send")
    public Result sendNotice(@RequestBody Notice notice) {
        return noticeService.sendNotice(notice);
    }

    /**
     * description TODO: 删除通知
     *
     * @param id
     *            通知ID
     * @return 操作结果
     */
    @DeleteMapping("/{id}")
    public Result delete(@PathVariable Long id) {
        noticeService.removeById(id);
        return Result.success("删除成功");
    }
}

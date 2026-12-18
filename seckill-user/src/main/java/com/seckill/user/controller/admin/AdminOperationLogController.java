package com.seckill.user.controller.admin;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.seckill.common.entity.OperationLog;
import com.seckill.common.core.Result;
import com.seckill.user.service.OperationLogService;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;

/**
 * 管理后台 - 操作日志
 *
 * @author 杨
 * @date 2026/10/21
 */
@RestController
@RequestMapping("/admin/operation-log")
public class AdminOperationLogController {

    @Resource
    private OperationLogService operationLogService;

    /**
     * 分页条件查询
     */
    @GetMapping("/page")
    public Result<IPage<OperationLog>> page(
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(required = false) String module,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String beginTime,
            @RequestParam(required = false) String endTime) {

        IPage<OperationLog> data = operationLogService.pageQuery(
                pageSize, pageNum, module, action, role, userId, keyword, status, beginTime, endTime);
        return Result.success(data);
    }

    /**
     * 删除单条日志
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        operationLogService.removeById(id);
        return Result.success(null);
    }
}
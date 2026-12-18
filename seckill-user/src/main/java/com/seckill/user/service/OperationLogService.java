package com.seckill.user.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.seckill.common.entity.OperationLog;

/**
 * 操作日志 Service
 *
 * @author 杨
 * @date 2026/10/21
 */
public interface OperationLogService extends IService<OperationLog> {

    /**
     * 分页条件查询操作日志
     */
    IPage<OperationLog> pageQuery(int pageSize, int pageNum,
                                  String module, String action,
                                  String role, Long userId,
                                  String keyword, Integer status,
                                  String beginTime, String endTime);
}
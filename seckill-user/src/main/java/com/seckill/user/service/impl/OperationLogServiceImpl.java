package com.seckill.user.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.seckill.common.entity.OperationLog;
import com.seckill.user.mapper.OperationLogMapper;
import com.seckill.user.service.OperationLogService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * 操作日志 Service 实现
 *
 * @author 杨
 * @date 2026/10/21
 */
@Service
public class OperationLogServiceImpl
        extends ServiceImpl<OperationLogMapper, OperationLog>
        implements OperationLogService {

    @Override
    public IPage<OperationLog> pageQuery(int pageSize, int pageNum,
                                         String module, String action,
                                         String role, Long userId,
                                         String keyword, Integer status,
                                         String beginTime, String endTime) {
        LambdaQueryWrapper<OperationLog> w = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(module))
            w.eq(OperationLog::getModule, module.trim());
        if (StringUtils.hasText(action))
            w.eq(OperationLog::getAction, action.trim().toUpperCase(Locale.ROOT));
        if (StringUtils.hasText(role))
            w.eq(OperationLog::getRole, role.trim().toLowerCase(Locale.ROOT));
        if (userId != null)
            w.eq(OperationLog::getUserId, userId);
        if (status != null)
            w.eq(OperationLog::getStatus, status);
        if (StringUtils.hasText(keyword))
            w.and(wrap -> wrap
                    .like(OperationLog::getDescription, keyword.trim())
                    .or()
                    .like(OperationLog::getUsername, keyword.trim())
                    .or()
                    .like(OperationLog::getRequestUri, keyword.trim()));
        if (StringUtils.hasText(beginTime))
            w.ge(OperationLog::getCreateTime, beginTime.trim());
        if (StringUtils.hasText(endTime))
            w.le(OperationLog::getCreateTime, endTime.trim());
        w.orderByDesc(OperationLog::getCreateTime);
        return this.page(new Page<>(pageNum, pageSize), w);
    }
}
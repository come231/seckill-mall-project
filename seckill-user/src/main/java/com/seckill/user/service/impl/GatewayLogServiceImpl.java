package com.seckill.user.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.seckill.user.entity.GatewayLog;
import com.seckill.user.mapper.GatewayLogMapper;
import com.seckill.user.service.GatewayLogService;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class GatewayLogServiceImpl extends ServiceImpl<GatewayLogMapper, GatewayLog> implements GatewayLogService {

    @Override
    public IPage<GatewayLog> pageQuery(
            int page,
            int size,
            String requestPath,
            String requestMethod,
            Integer status,
            Long userId,
            String ip,
            String messageKeyword,
            LocalDateTime beginTime,
            LocalDateTime endTime) {
        LambdaQueryWrapper<GatewayLog> w = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(requestPath)) {
            w.like(GatewayLog::getRequestPath, requestPath.trim());
        }
        if (StringUtils.hasText(requestMethod)) {
            w.eq(GatewayLog::getRequestMethod, requestMethod.trim().toUpperCase());
        }
        if (status != null) {
            w.eq(GatewayLog::getStatus, status);
        }
        if (userId != null) {
            w.eq(GatewayLog::getUserId, userId);
        }
        if (StringUtils.hasText(ip)) {
            w.like(GatewayLog::getIp, ip.trim());
        }
        if (StringUtils.hasText(messageKeyword)) {
            w.like(GatewayLog::getMessage, messageKeyword.trim());
        }
        if (beginTime != null) {
            w.ge(GatewayLog::getCreateTime, beginTime);
        }
        if (endTime != null) {
            w.le(GatewayLog::getCreateTime, endTime);
        }
        w.orderByDesc(GatewayLog::getCreateTime);
        return page(new Page<>(page, size), w);
    }
}

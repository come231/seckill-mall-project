package com.seckill.user.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.seckill.user.entity.GatewayLog;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;

public interface GatewayLogService extends IService<GatewayLog> {

    IPage<GatewayLog> pageQuery(
            int page,
            int size,
            String requestPath,
            String requestMethod,
            Integer status,
            Long userId,
            String ip,
            String messageKeyword,
            LocalDateTime beginTime,
            LocalDateTime endTime);
}

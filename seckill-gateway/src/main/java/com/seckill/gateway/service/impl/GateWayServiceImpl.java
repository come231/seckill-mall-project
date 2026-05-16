package com.seckill.gateway.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.seckill.common.core.Result;
import com.seckill.gateway.entity.GateWayLog;
import com.seckill.gateway.mapper.GateWayMapper;
import com.seckill.gateway.service.GateWayService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * @author 杨
 * @version 1.0
 * @date 2026/5/3 11:23
 * @description TODO: 类功能描述
 */
@Slf4j
@Service
public class GateWayServiceImpl extends ServiceImpl<GateWayMapper, GateWayLog> implements GateWayService {
    /**
     * 分页查询网关日志
     */
    public Result<IPage<GateWayLog>> getAll(Integer pageSize, Integer pageNum) {
        LambdaQueryWrapper<GateWayLog> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.orderByDesc(GateWayLog::getCreateTime);
        IPage<GateWayLog> pages = this.page(new Page<>(pageNum, pageSize), queryWrapper);
        return Result.success(pages);
    }

}

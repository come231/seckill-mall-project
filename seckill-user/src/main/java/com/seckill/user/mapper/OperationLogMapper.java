package com.seckill.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.seckill.common.entity.OperationLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * 操作日志 Mapper
 *
 * @author 杨
 * @date 2026/10/21
 */
@Mapper
public interface OperationLogMapper extends BaseMapper<OperationLog> {
}
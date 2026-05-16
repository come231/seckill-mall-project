package com.seckill.gateway.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * @author 杨
 * @version 1.0
 * @date 2026/5/3 11:16
 * @description TODO: 类功能描述
 */
@Data
@TableName("gateway_log")
public class GateWayLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String requestPath;
    private String requestMethod;
    private String ip;
    private Long costTime;
    private LocalDateTime createTime;
    private int status;
    private String message;

}

package com.seckill.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 网关访问日志（表 {@code gateway_log}，由网关服务写入） */
@Data
@TableName("gateway_log")
public class GatewayLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String requestPath;
    private String requestMethod;
    private String ip;
    private Long costTime;
    private LocalDateTime createTime;
    /** 过滤器业务状态码（如 200、401、201） */
    private Integer status;
    private String message;
}

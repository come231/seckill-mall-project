package com.seckill.common.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 操作日志实体（表 {@code sys_operation_log}）
 *
 * @author 杨
 * @date 2026/10/21
 */
@Data
@TableName("sys_operation_log")
public class OperationLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 操作用户ID */
    private Long userId;

    /** 操作用户名（冗余） */
    private String username;

    /** 角色: admin / user / anonymous */
    private String role;

    /** 操作模块: 商品 / 订单 / 库存 / 用户 / 通知 / 登录 */
    private String module;

    /** 操作动作: 创建 / 更新 / 删除 / 查询 / 下单 / 支付 / 取消 / 登录 / 注册 */
    private String action;

    /** 操作描述 */
    private String description;

    /** 操作目标ID */
    private String targetId;

    /** 请求IP */
    private String ip;

    /** 请求路径 */
    private String requestUri;

    /** HTTP 方法 */
    private String method;

    /** 请求参数 */
    private String params;

    /** 操作结果: 1=成功 0=失败 */
    private Integer status;

    /** 失败原因 */
    private String errorMsg;

    /** 耗时(毫秒) */
    private Long costMs;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
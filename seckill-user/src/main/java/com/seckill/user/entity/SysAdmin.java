package com.seckill.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

import com.seckill.common.core.BaseEntity;
import lombok.Data;

/** 系统管理员实体类 对应数据库表：sys_admin */
@Data
@TableName("sys_admin")
public class SysAdmin extends BaseEntity {

    /** 管理员ID（主键自增） */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 管理员账号 */
    private String adminName;

    /** 密码（加密存储） */
    private String password;

    /** 管理员昵称 */
    private String nickName;

    /** 角色 1-普通管理员 2-超级管理员 */
    private Integer role;

    /** 状态 0-禁用 1-正常 */
    private Integer status;

    /** 最后登录时间 */
    private LocalDateTime lastLoginTime;
}

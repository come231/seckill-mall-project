package com.seckill.common.annotation;

import java.lang.annotation.*;

/**
 * 操作日志注解 —— 标注在 Controller 方法上即可自动记录操作日志
 *
 * @author 杨
 * @date 2026/10/21
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface OpLog {

    /** 操作模块（默认从类名推断） */
    String module() default "";

    /** 操作动作 */
    String action() default "";

    /** 操作描述（支持 SpEL，如 "'删除用户' + #id"） */
    String desc() default "";

    /** 是否记录请求参数（默认 true，密码等敏感字段需设为 false） */
    boolean logParams() default true;

    /** 是否记录响应（默认 false） */
    boolean logResult() default false;
}
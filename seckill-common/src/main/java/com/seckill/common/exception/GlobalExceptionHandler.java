package com.seckill.common.exception;

import com.seckill.common.core.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 全局异常处理器 统一捕获所有异常，返回标准格式 */
@Slf4j
// @ControllerAdvice和@ResponseBody两个注解的结合
// 用于全局捕获Controller层异常，并直接返回JSON格式数据
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 捕获业务异常 */
    // 该注解标记方法为异常处理方法，指定要捕获的异常类型
    @ExceptionHandler(ServiceException.class)
    public Result<?> serviceExceptionHandler(ServiceException e) {
        log.error("业务异常：{}", e.getMsg());
        return Result.error(e.getMsg());
    }

    /**
     * 捕获参数异常
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Result<?> methodArgumentNotValidExceptionHandler(MethodArgumentNotValidException e) {
        String message=e.getBindingResult().getFieldError().getDefaultMessage();
        log.error("参数异常：{}", message);
        return Result.error(message);
    }


    /** 捕获系统异常 */
    @ExceptionHandler(Exception.class)
    public Result<?> exceptionHandler(Exception e) {
        log.error("系统异常：", e);
        return Result.error("服务器繁忙，请稍后再试");
    }
}

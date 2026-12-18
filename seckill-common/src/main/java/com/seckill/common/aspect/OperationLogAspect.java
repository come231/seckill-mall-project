package com.seckill.common.aspect;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.seckill.common.annotation.OpLog;
import com.seckill.common.entity.OperationLog;
import com.seckill.common.util.RedisUtil;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

/**
 * 操作日志 AOP 切面
 * <p>
 * 拦截所有带 {@link OpLog} 注解的 Controller 方法，异步写入 Redis 队列，
 * 由定时任务批量刷入 MySQL，避免 IO 阻塞业务线程。
 * </p>
 *
 * @author 杨
 * @date 2026/10/21
 */
@Slf4j
@Aspect
@Component
public class OperationLogAspect {

    private static final String OP_LOG_QUEUE_KEY = "sys:oplog:queue";
    private static final int MAX_PARAMS_LENGTH = 2000;

    @Resource
    private RedisUtil redisUtil;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final ThreadPoolExecutor asyncExecutor = new ThreadPoolExecutor(
            2, 4, 60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(2000),
            r -> { Thread t = new Thread(r, "oplog-async"); t.setDaemon(true); return t; },
            new ThreadPoolExecutor.DiscardOldestPolicy()
    );

    @Pointcut("@annotation(com.seckill.common.annotation.OpLog)")
    public void opLogPointcut() {}

    @Around("opLogPointcut()")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
        long start = System.currentTimeMillis();
        boolean success = true;
        String errorMsg = null;
        Object result = null;
        try {
            result = joinPoint.proceed();
            return result;
        } catch (Throwable t) {
            success = false;
            errorMsg = t.getMessage();
            if (errorMsg == null) errorMsg = t.getClass().getSimpleName();
            throw t;
        } finally {
            long costMs = System.currentTimeMillis() - start;
            try {
                OperationLog opLog = buildLog(joinPoint, success, errorMsg, costMs);
                asyncExecutor.execute(() -> pushToQueue(opLog));
            } catch (Exception e) {
                log.warn("操作日志采集异常（已忽略）: {}", e.getMessage());
            }
        }
    }

    private OperationLog buildLog(ProceedingJoinPoint joinPoint,
                                  boolean success, String errorMsg, long costMs) {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        OpLog annotation = method.getAnnotation(OpLog.class);

        OperationLog opLog = new OperationLog();
        opLog.setModule(annotation.module());
        opLog.setAction(annotation.action());
        opLog.setDescription(annotation.desc());
        opLog.setStatus(success ? 1 : 0);
        opLog.setErrorMsg(errorMsg);
        opLog.setCostMs(costMs);
        opLog.setCreateTime(LocalDateTime.now());

        // HTTP 上下文
        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            HttpServletRequest req = attrs.getRequest();
            opLog.setIp(getClientIp(req));
            opLog.setRequestUri(req.getRequestURI());
            opLog.setMethod(req.getMethod());
        }

        // 用户信息（从 Header 或 Attribute 中提取）
        if (attrs != null) {
            HttpServletRequest req = attrs.getRequest();
            String userId = req.getHeader("X-User-Id");
            if (userId == null) userId = (String) req.getAttribute("userId");
            if (userId != null) {
                try { opLog.setUserId(Long.valueOf(userId)); } catch (NumberFormatException ignored) {}
            }
            String username = req.getHeader("X-Username");
            if (username == null) username = (String) req.getAttribute("username");
            opLog.setUsername(username);
            // 角色推断：admin 路径 → admin，否则 user
            String uri = req.getRequestURI();
            opLog.setRole(uri.contains("/admin") ? "admin" : (userId != null ? "user" : "anonymous"));
        } else {
            opLog.setRole("anonymous");
        }

        // 请求参数（敏感字段脱敏）
        if (annotation.logParams()) {
            opLog.setParams(extractParams(joinPoint));
        }

        return opLog;
    }

    /** 提取方法参数（排除 HttpServletRequest/Response，限制长度） */
    private String extractParams(ProceedingJoinPoint joinPoint) {
        Object[] args = joinPoint.getArgs();
        if (args == null || args.length == 0) return null;
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Parameter[] parameters = signature.getMethod().getParameters();
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof HttpServletRequest
                    || args[i] instanceof javax.servlet.http.HttpServletResponse) continue;
            String name = parameters[i].getName();
            // 脱敏密码字段
            if (name.contains("password") || name.contains("pwd")
                    || name.contains("secret") || name.contains("token")) {
                map.put(name, "***");
            } else {
                map.put(name, args[i]);
            }
        }
        if (map.isEmpty()) return null;
        try {
            String json = objectMapper.writeValueAsString(map);
            return json.length() > MAX_PARAMS_LENGTH
                    ? json.substring(0, MAX_PARAMS_LENGTH) + "...(truncated)" : json;
        } catch (JsonProcessingException e) {
            return map.toString();
        }
    }

    private void pushToQueue(OperationLog opLog) {
        try {
            String json = objectMapper.writeValueAsString(opLog);
            redisUtil.leftPush(OP_LOG_QUEUE_KEY, json);
        } catch (Exception e) {
            log.warn("操作日志入 Redis 队列失败: {}", e.getMessage());
        }
    }

    /** 取真实IP（穿透代理） */
    private static String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("X-Real-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return ip;
    }
}
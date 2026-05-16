package com.seckill.gateway.aspect;

import com.seckill.common.util.CommonUtil;
import com.seckill.gateway.entity.GateWayLog;
import com.seckill.gateway.service.GateWayService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import javax.annotation.PostConstruct;
import javax.xml.crypto.Data;

import java.net.InetSocketAddress;
import java.security.Key;
import java.time.LocalDateTime;
import java.time.LocalTime;


/**
 * @author 杨
 * @version 1.0
 * @date 2026/5/3 10:35
 * @description TODO: 类功能描述
 */
@Slf4j
@Aspect
@Component
public class GatewayAspect {
    @Autowired
    private GateWayService gateWayService;

    //定义切点
    @Pointcut("execution(* com.seckill.gateway.filter.JwtAuthFilter.filter(..))")
    public void pointcut() {
    }


//    @Before("pointcut()")
//    public void Before(JoinPoint joinPoint) {
//        System.out.println("进入切面");
//    }
//
//    @After("pointcut()")
//    public void After(JoinPoint joinPoint) {
//        System.out.println("离开切面");
//    }

    @Around("pointcut()")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
        //获取参数
        Object[] params=joinPoint.getArgs();
        ServerWebExchange exchange= (ServerWebExchange) params[0];
        GatewayFilterChain chain= (GatewayFilterChain) params[1];
        //记录开始时间
        long start=System.currentTimeMillis();
        //获取请求信息
        ServerHttpRequest request = exchange.getRequest();
        // 获取请求方法
        HttpMethod method=request.getMethod();
        // 获取http方法名称（类型）
        String httpMethod=method.name();
        //获取请求Ip
        String ip=getRealIp(request);
        //获取请求路径
        String path=request.getPath().toString();
        Mono<Void> result =null;
        try{
            result = (Mono<Void>) joinPoint.proceed();
        }catch (Throwable e){
            //记录日志
            String message ="过滤器执行异常"+e.getMessage();
            extracted(start, message,ip, httpMethod, path,500,0L);
            throw e;
        }
        String message="成功";
        Integer status=200;
        Long userId=0L;
        //判断是否通过过滤器，并设置状态码和信息
        if(CommonUtil.isNotEmpty((String) exchange.getAttribute("FILTER_ERROR_MSG"))){
            message=exchange.getAttribute("FILTER_ERROR_MSG");
            status=exchange.getAttribute("FILTER_ERROR_CODE");
        }else if(CommonUtil.isNotEmpty((String)exchange.getAttribute("FILTER_SUCCESS_MSG"))){
            message=exchange.getAttribute("FILTER_SUCCESS_MSG");
            status=exchange.getAttribute("FILTER_SUCCESS_CODE");
        }
        if(CommonUtil.isNotEmpty((Long) exchange.getAttribute("USER_ID"))){
            userId=exchange.getAttribute("USER_ID");
        }
        final String msg=message;
        final Integer status1=status;
        final Long userId1=userId;
        final String ip1=ip;
        return result.doFinally(signalType -> {
            //记录日志
            extracted(start, msg, ip1,httpMethod, path,status1,userId1);
        });
    }

    private void extracted(long start, String message,String ip,
                           String httpMethod, String path,Integer status,Long userId) {
        long cost=System.currentTimeMillis()- start;
        GateWayLog log1=new GateWayLog();
        log1.setMessage(message);
        log1.setStatus(status);
        log1.setCostTime(cost);
        log1.setCreateTime(LocalDateTime.now());
        log1.setUserId(userId);
        log1.setRequestMethod(httpMethod);
        log1.setRequestPath(path);
        log1.setIp(ip);
        //保存日志
        log.info("网关请求日志：{}", log1);
        // ✅ 异步保存，不阻塞网关主线程
        Mono.fromRunnable(() -> gateWayService.save(log1))
            .subscribeOn(Schedulers.boundedElastic())
            .subscribe();
    }

    /** 与 JwtUtil#getUserIdFromClaims 一致：避免 userId 在 JWT 中为 Integer 时 Long 强转失败 */
    private static Long readUserId(Claims claims) {
        if (claims == null) {
            return null;
        }
        Object v = claims.get("userId");
        if (v == null) {
            return null;
        }
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        try {
            return Long.parseLong(v.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // 工具方法
    private String getRealIp(ServerHttpRequest request) {
        String xff = request.getHeaders().getFirst("X-Forwarded-For");
        if (xff != null && !xff.isBlank() && !"unknown".equalsIgnoreCase(xff)) {
            return xff.split(",")[0].trim();
        }

        InetSocketAddress remote = request.getRemoteAddress();
        return remote != null ? remote.getAddress().getHostAddress() : "unknown";
    }

//    @AfterThrowing("pointcut()")
//    public void afterThrowing() {
//        System.out.println("出现异常才执行的后置");
//    }
//
//    @AfterReturning("pointcut()")
//    public void afterReturning() {
//        System.out.println("出现异常不执行的后置");
//    }
//    @PostConstruct
//    public void init() {
//        System.out.println("初始化切面");
//    }
}

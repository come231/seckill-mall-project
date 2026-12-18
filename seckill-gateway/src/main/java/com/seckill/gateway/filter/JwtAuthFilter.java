package com.seckill.gateway.filter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.security.Key;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@Slf4j
public class JwtAuthFilter implements GlobalFilter, Ordered {

    @Autowired
    private StringRedisTemplate StringRedisTemplate;

    // 🔥 必须和 JwtUtil 完全一致
    private static final String SECRET_STRING = "seckill-mall-jwt-secret-key-2024-very-long-secret-key-for-hs256";
    private static final Key SECRET_KEY = Keys.hmacShaKeyFor(SECRET_STRING.getBytes());

    private static final String TOKEN_PREFIX = "Bearer ";
    private static final String TOKEN_BLACKLIST = "token:blacklist:";
    private static final String REFRESH_TOKEN_KEY = "refresh_token:";
    private static final String ADMIN_REFRESH_TOKEN_KEY = "admin:refresh_token:";

    // 白名单
    private static final List<String> WHITE_LIST = Arrays.asList(
                    "/user/login",
                    "/user/logout",
                    "/user/register",
                    "/user/refresh",
                    "/product/list",
                    "/product/seckill/list",
                    "/product/top-sales",
                    "/product/categories",
                    "/product/\\d+",
                    "/notice/system",
                    "/notice/unread/system/count",
                    "/stock/list",
                    "/admin/login",
                    "/notice/*",
                    // AI 智能客服路由：匿名访客可问 FAQ，登录态由客服侧 MallTokenVerifier 自行验签
                    "/robot/",
                    // User order routes (require authentication but not in white list)

                    // User notice routes (require authentication)
                    // Admin management routes
                    "/admin/user/list",
                    "/admin/user/update",
                    "/admin/user/delete",
                    "/admin/user/status",
                    "/admin/product/list",
                    "/admin/product/add",
                    "/admin/product/update",
                    "/admin/product/\\d+",
                    "/admin/order/list",
                    "/admin/order/update",
                    "/admin/order/deliver",
                    "/admin/notice/list",
                    "/admin/notice/send",
                    "/admin/notice/update",
                    "/admin/notice/\\d+",
                    // Stock management routes
                    "/stock/list",
                    "/stock/add",
                    "/stock/add/seckill",
                    "/stock/\\d+",
                    "/stock/redis");

    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();
        log.info("请求路径：{}", path);

        // 购物车：除「登录后合并」外均允许匿名，由购物车服务用 Cookie 承载未登录态
        if (isCartGuestAllowedPath(path)) {
            exchange .getAttributes().put("FILTER_SUCCESS_MSG","允许未登录操作购物车");
            exchange .getAttributes().put("FILTER_SUCCESS_CODE",201);
            return chain.filter(exchange);
        }

        // 白名单直接放行
        for (String white : WHITE_LIST) {
            if (path.contains(white)) {
                exchange .getAttributes().put("FILTER_SUCCESS_MSG","白名单放行");
                exchange .getAttributes().put("FILTER_SUCCESS_CODE",202);
                return chain.filter(exchange);
            }
        }

        // 正则放行
        if (path.matches(".*/product/\\d+.*")
                        || path.matches(".*/admin/product/\\d+.*")
                        || path.matches(".*/admin/notice/\\d+.*")
                        || path.matches(".*/stock/\\d+.*")
                        || path.matches(".*/order/\\d+.*")
                        || path.matches(".*/order/cancel/\\d+.*")
                        || path.matches(".*/order/pay/\\d+.*")
                        || path.matches(".*/order/confirm/\\d+.*")) {
            return chain.filter(exchange);
        }

        // 获取 token
        String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith(TOKEN_PREFIX)) {
            return onError(exchange, "请先登录", HttpStatus.UNAUTHORIZED);
        }

        String token = authHeader.substring(TOKEN_PREFIX.length());
        log.info("前端传入Token：{}", token);

        try {
            // 🔥 解析 Token
            Claims claims = Jwts.parserBuilder().setSigningKey(SECRET_KEY).build().parseClaimsJws(token).getBody();

            Long userId = readUserId(claims);


            log.info("Token解析成功：userId={}", userId);

            // 检查过期
            if (claims.getExpiration().before(new Date())) {
                return onError(exchange, "Token已过期", HttpStatus.UNAUTHORIZED);
            }

            if (userId == null) {
                return onError(exchange, "Token无效：缺少用户标识", HttpStatus.UNAUTHORIZED);
            }
            exchange.getAttributes().put("USER_ID",userId);
            String username = claims.get("username", String.class);
            String role = claims.get("role", String.class);

            // 黑名单检查
            String blackKey = TOKEN_BLACKLIST + token;
            Boolean blacked = StringRedisTemplate.hasKey(blackKey);
            if (Boolean.TRUE.equals(blacked)) {
                return onError(exchange, "Token已失效", HttpStatus.UNAUTHORIZED);
            }

            // 封装用户信息
            ServerHttpRequest mutatedRequest = request
                            .mutate()
                            .header("X-User-Id", String.valueOf(userId))
                            .header("X-Username", username)
                            .header("X-Role", role == null ? "user" : role)
                            .build();

            // ======================
            // Token 自动刷新（安全版）
            // ======================
            long expireLeft = claims.getExpiration().getTime() - System.currentTimeMillis();
            if (expireLeft < 5 * 60 * 1000) {
                String refreshKey = "admin".equals(role)
                                ? ADMIN_REFRESH_TOKEN_KEY + userId
                                : REFRESH_TOKEN_KEY + userId;
                String refreshToken = stringRedisTemplate.opsForValue().get(refreshKey);

                if (refreshToken != null) {
                    try {
                        // 验证刷新token
                        Jwts.parserBuilder().setSigningKey(SECRET_KEY).build().parseClaimsJws(refreshToken);

                        // 生成新token
                        Map<String, Object> newClaims = new HashMap<>();
                        newClaims.put("userId", userId);
                        newClaims.put("username", username);
                        if (role != null)
                            newClaims.put("role", role);

                        String newToken = Jwts.builder()
                                        .setClaims(newClaims)
                                        .setIssuedAt(new Date())
                                        .setExpiration(new Date(System.currentTimeMillis() + 30 * 60 * 1000))
                                        .signWith(SECRET_KEY)
                                        .compact();

                        // 新请求
                        ServerHttpRequest newRequest = request
                                        .mutate()
                                        .header(HttpHeaders.AUTHORIZATION, TOKEN_PREFIX + newToken)
                                        .header("X-User-Id", String.valueOf(userId))
                                        .header("X-Username", username)
                                        .header("X-Role", role == null ? "user" : role)
                                        .build();

                        // 写入响应头
                        exchange.getResponse().getHeaders().add("X-New-Token", newToken);
                        log.info("✅ Token 刷新成功：{}", username);
                        exchange .getAttributes().put("FILTER_SUCCESS_MSG","Token刷新成功！");
                        exchange .getAttributes().put("FILTER_SUCCESS_CODE",200);
                        return chain.filter(exchange.mutate().request(newRequest).build());

                    } catch (Exception e) {
                        log.warn("刷新Token失败，使用旧Token：{}", e.getMessage());
                        // 🔥 关键：失败了也要继续访问！
                        exchange .getAttributes().put("FILTER_SUCCESS_MSG","Token刷新失败！");
                        exchange .getAttributes().put("FILTER_SUCCESS_CODE",200);
                        return chain.filter(exchange.mutate().request(mutatedRequest).build());
                    }
                }
            }
            exchange .getAttributes().put("FILTER_SUCCESS_MSG","Token验证成功！");
            exchange .getAttributes().put("FILTER_SUCCESS_CODE",200);
            // 正常通过
            return chain.filter(exchange.mutate().request(mutatedRequest).build());

        } catch (Exception e) {
            log.error("🔥 Token 解析失败：{}", e.getMessage());
            return onError(exchange, "Token无效：" + e.getMessage(), HttpStatus.UNAUTHORIZED);
        }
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

    /**
     * 与 CartController 一致：/cart/merge 需登录，其余接口未登录可访问（Cookie 购物车）
     */
    private static boolean isCartGuestAllowedPath(String path) {
        if (path == null || !path.startsWith("/cart")) {
            return false;
        }
        // 需登录：Cookie 合并、本机缓存合并
        if ("/cart/merge".equals(path) || "/cart/batch-import".equals(path)) {
            return false;
        }
        return true;
    }

    private Mono<Void> onError(ServerWebExchange exchange, String msg, HttpStatus status) {
        //把错误信息存入exchange属性
        exchange .getAttributes().put("FILTER_ERROR_MSG",msg);
        exchange.getAttributes().put("FILTER_ERROR_CODE",status.value());

        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

        Map<String, Object> result = new HashMap<>();
        result.put("code", status.value());
        result.put("msg", msg);
        result.put("data", null);

        try {
            byte[] bytes = objectMapper.writeValueAsBytes(result);
            DataBuffer buffer = response.bufferFactory().wrap(bytes);
            return response.writeWith(Mono.just(buffer));
        } catch (JsonProcessingException e) {
            return response.setComplete();
        }
    }

    @Override
    public int getOrder() {
        return -100;
    }
}

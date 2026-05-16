package com.seckill.common.util;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.security.Key;
import java.util.Date;
import java.util.Map;

public class JwtUtil {
    // 私钥
    private static final String SECRET_STRING = "seckill-mall-jwt-secret-key-2024-very-long-secret-key-for-hs256";

    private static final Key SECRET_KEY = Keys.hmacShaKeyFor(SECRET_STRING.getBytes());

    // 访问令牌过期时间：30分钟 (1800000毫秒)
    private static final long ACCESS_TOKEN_EXPIRATION = 30 * 60 * 1000L;

    // 刷新令牌过期时间：7天 (604800000毫秒)
    private static final long REFRESH_TOKEN_EXPIRATION = 7 * 24 * 60 * 60 * 1000L;

    /**
     * 生成访问令牌（30分钟过期）
     *
     * @param claims
     *            载荷数据
     * @return 访问令牌
     */
    public static String generateAccessToken(Map<String, Object> claims) {
        return Jwts.builder()
            .setClaims(claims)
            .setIssuedAt(new Date())
            .setExpiration(new Date(System.currentTimeMillis() + ACCESS_TOKEN_EXPIRATION))
            .signWith(SECRET_KEY)
            .compact();
    }

    /**
     * 生成刷新令牌（7天过期）
     *
     * @param claims
     *            载荷数据
     * @return 刷新令牌
     */
    public static String generateRefreshToken(Map<String, Object> claims) {
        return Jwts.builder()
            .setClaims(claims)
            .setIssuedAt(new Date())
            .setExpiration(new Date(System.currentTimeMillis() + REFRESH_TOKEN_EXPIRATION))
            .signWith(SECRET_KEY)
            .compact();
    }

    /**
     * 验证并解析Token
     *
     * @param token
     *            Token字符串
     * @return Claims对象
     */
    public static Claims parseToken(String token) {
        return Jwts.parserBuilder().setSigningKey(SECRET_KEY).build().parseClaimsJws(token).getBody();
    }

    /**
     * 检查Token是否过期
     *
     * @param token
     *            Token字符串
     * @return 是否过期
     */
    public static boolean isTokenExpired(String token) {
        try {
            Claims claims = parseToken(token);
            Date expiration = claims.getExpiration();
            return expiration.before(new Date());
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * 从Token中获取Claims（兼容旧方法）
     *
     * @param token
     *            Token字符串
     * @return Claims对象
     */
    public static Claims getClaims(String token) {
        return parseToken(token);
    }

    /** 从 Claims 读取 userId（兼容 JWT 将数值存成 Integer 的情况，避免 get(..., Long.class) 抛错导致 401） */
    public static Long getUserIdFromClaims(Claims claims) {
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
     * 生成Token（兼容旧方法，默认生成访问令牌）
     *
     * @param claims
     *            载荷数据
     * @return 访问令牌
     */
    public static String generateToken(Map<String, Object> claims) {
        return generateAccessToken(claims);
    }
}

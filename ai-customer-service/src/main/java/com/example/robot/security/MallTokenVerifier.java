package com.example.robot.security;

import com.example.robot.config.RobotProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * 商城 access token 验签器:客服要查「本账户订单」,身份只能来自前端带来的商城 JWT。
 *
 * <p><b>为什么是「照抄一份」而不是复用 seckill-common</b>:本工程是独立的 Boot 3.5.15 / Java 21 应用,
 * 而 seckill-common 是 Boot 2.7 / Java 11(`release=11`)且带 javax.servlet 依赖,拉进来冲突远大于
 * 这几十行代码。代价是两边的密钥与算法约定没有编译期关联——<b>改 seckill-common 的
 * {@code JwtUtil} 时必须同步改这里</b>,密钥本身放 local-keys.properties 统一管理。</p>
 *
 * <p><b>身份只从这里出</b>:userId 永远不作为工具参数暴露给模型,模型无法选择查谁的订单。</p>
 *
 * <p>已知边界(有意保留):{@code JwtUtil.generateRefreshToken} 用同一把密钥、同样的
 * {@code userId}/{@code username} claims,只有 exp 是 7 天——所以刷新令牌同样能通过验签。
 * 要彻底区分得给 seckill-common 的 token 加 {@code typ} claim(改公共模块),本次不做。</p>
 */
@Component
public class MallTokenVerifier {

    private static final Logger log = LoggerFactory.getLogger(MallTokenVerifier.class);

    /** HS256 要求密钥至少 256 bit;短于此值 jjwt 的 hmacShaKeyFor 会抛 WeakKeyException。 */
    private static final int MIN_SECRET_BYTES = 32;

    private final RobotProperties properties;

    /** 为 null 表示未配置/密钥太弱,验签功能关闭(降级为只能匿名对话),而不是让每个请求都 500。 */
    private volatile SecretKey secretKey;

    public MallTokenVerifier(RobotProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void init() {
        String secret = properties.getJwt() == null ? null : properties.getJwt().getSecret();
        if (secret == null || secret.isBlank()) {
            log.error("[jwt] 未配置 robot.jwt.secret(应放在 local-keys.properties),"
                    + "客服将无法识别用户身份:订单类工具一律要求登录。");
            return;
        }
        // 与 JwtUtil 的 SECRET_STRING.getBytes() 等价:密钥是纯 ASCII 时平台默认编码不影响结果。
        // 显式写 UTF_8 是为了将来换非 ASCII 密钥时两边不会悄悄分叉。
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        // ⚠️ 但 JwtUtil 用的是无参 getBytes()(平台默认编码)。密钥一旦含非 ASCII 字符,
        // 中文 Windows(GBK)下那边算出的字节就和这里的 UTF-8 字节不同 →
        // 两边密钥"看起来一样"却互相验不过,表现为所有用户都「请先登录」,极难排查。
        // 不阻断启动(现有 ASCII 密钥没这个问题),但必须把错误方向指出来。
        if (secret.chars().anyMatch(c -> c > 0x7F)) {
            log.error("[jwt] robot.jwt.secret 含非 ASCII 字符:JwtUtil 用平台默认编码取字节,"
                    + "本类用 UTF-8,两边可能算出不同密钥 → 全部用户都会被判为未登录。"
                    + "请改用纯 ASCII 密钥,或把 JwtUtil 的 getBytes() 也改成 UTF_8。");
        }
        if (bytes.length < MIN_SECRET_BYTES) {
            log.error("[jwt] robot.jwt.secret 长度不足 {} 字节(实际 {}),HS256 无法使用;"
                    + "客服将无法识别用户身份,订单类工具一律要求登录。", MIN_SECRET_BYTES, bytes.length);
            return;
        }
        this.secretKey = Keys.hmacShaKeyFor(bytes);
        log.info("[jwt] 商城 token 验签已启用(密钥 {} 字节)", bytes.length);
    }

    /**
     * 验签并取出 userId。
     *
     * <p>签名不符/过期/格式错一律返回空,不抛给上层;过期单独按 INFO 记——access token 只有 30 分钟,
     * 长会话里过期是常态,当成攻击会把人带到错误方向。</p>
     *
     * @param token 前端带来的商城 access token(可带 "Bearer " 前缀)
     * @return 验签通过且含有 userId 时返回该 id,否则返回空
     */
    public Optional<Long> verify(String token) {
        SecretKey key = this.secretKey;
        if (key == null || token == null || token.isBlank()) {
            return Optional.empty();
        }
        String raw = token.trim();
        if (raw.regionMatches(true, 0, "Bearer ", 0, 7)) {
            raw = raw.substring(7).trim();
        }
        if (raw.isEmpty()) {
            return Optional.empty();
        }
        try {
            // parseClaimsJws 会自行校验签名与 exp;签名比较用的是 MessageDigest.isEqual(常量时间),
            // 不要在外面再包一层手写比较,那只会更弱。
            Claims claims = Jwts.parserBuilder().setSigningKey(key).build().parseClaimsJws(raw).getBody();
            return Optional.ofNullable(userIdOf(claims));
        } catch (ExpiredJwtException e) {
            log.info("[jwt] 商城 token 已过期,本轮按未登录处理;提示用户刷新页面即可继续查订单");
            return Optional.empty();
        } catch (Exception e) {
            log.debug("[jwt] 商城 token 验签失败: {}", e.toString());
            return Optional.empty();
        }
    }

    /**
     * 从 claims 取 userId,兼容 JSON 整数反序列化成 Integer/Long 两种情形。
     * 直接 {@code claims.get("userId", Long.class)} 对每个真实用户都会抛 RequiredTypeException。
     */
    private static Long userIdOf(Claims claims) {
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
}

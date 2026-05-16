package com.seckill.user.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.seckill.common.core.Result;
import com.seckill.common.dto.LoginDTO;
import com.seckill.common.dto.UserDTO;
import com.seckill.common.exception.ServiceException;
import com.seckill.common.util.BeanConvertUtils;
import com.seckill.common.util.JwtUtil;
import com.seckill.common.util.RedisUtil;
import com.seckill.user.entity.User;
import com.seckill.user.mapper.UserMapper;
import com.seckill.user.service.UserService;
import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.DigestUtils;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 用户服务实现类
 * 处理用户注册、登录、信息查询等业务
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 用户业务实现类
 */
@Slf4j
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements UserService {

    @Autowired
    private RedisUtil redisUtil;

    private static final String TOKEN_BLACKLIST = "token:blacklist:";
    private static final String USER_INFO = "user:info:";
    private static final String LOGIN_FAIL_COUNT = "login:fail:";
    private static final String REFRESH_TOKEN_KEY = "refresh_token:";

    /**
     * description TODO: 用户注册
     *
     * @param loginDTO
     *            登录DTO
     * @return 注册结果
     */
    @Override
    public Result register(LoginDTO loginDTO) {
        if (loginDTO.getUsername() == null || loginDTO.getPassword() == null) {
            throw new ServiceException("用户名和密码不能为空");
        }
        User existUser = lambdaQuery().eq(User::getUsername, loginDTO.getUsername()).one();
        if (existUser != null) {
            throw new ServiceException("用户名已存在");
        }
        User user = new User();
        user.setUsername(loginDTO.getUsername());
        user.setPassword(DigestUtils.md5DigestAsHex(loginDTO.getPassword().getBytes()));
        user.setPhone(loginDTO.getPhone());
        user.setStatus(1);
        save(user);
        return Result.success("注册成功");
    }

    /**
     * description TODO: 用户登录
     *
     * @param loginDTO
     *            登录DTO
     * @return 登录结果（包含token）
     */
    @Override
    public Result login(LoginDTO loginDTO) {
        if (loginDTO.getUsername() == null || loginDTO.getPassword() == null) {
            throw new ServiceException("用户名和密码不能为空");
        }
        String failKey = LOGIN_FAIL_COUNT + loginDTO.getUsername();
        Object failCount = redisUtil.get(failKey);
        if (failCount != null && Integer.parseInt(failCount.toString()) >= 5) {
            throw new ServiceException("登录失败次数过多，账户已锁定30分钟");
        }
        User user = lambdaQuery().eq(User::getUsername, loginDTO.getUsername()).one();
        if (user == null) {
            redisUtil.set(failKey, (failCount == null ? 0 : Integer.parseInt(failCount.toString())) + 1,
                            30, TimeUnit.MINUTES);
            throw new ServiceException("用户名或密码错误");
        }
        String md5Password = DigestUtils.md5DigestAsHex(loginDTO.getPassword().getBytes());
        if (!user.getPassword().equals(md5Password)) {
            redisUtil.set(failKey, (failCount == null ? 0 : Integer.parseInt(failCount.toString())) + 1,
                            30, TimeUnit.MINUTES);
            throw new ServiceException("用户名或密码错误");
        }
        if (user.getStatus() == 0) {
            throw new ServiceException("账户已被禁用");
        }
        redisUtil.delete(failKey);

        // 生成访问令牌（30分钟）和刷新令牌（7天）
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", user.getId());
        claims.put("username", user.getUsername());

        String accessToken = JwtUtil.generateAccessToken(claims);
        String refreshToken = JwtUtil.generateRefreshToken(claims);

        // 存储刷新令牌到Redis，过期时间7天
        String refreshTokenKey = REFRESH_TOKEN_KEY + user.getId();
        redisUtil.set(refreshTokenKey, refreshToken, 7, TimeUnit.DAYS);

        UserDTO userDTO = BeanConvertUtils.convert(user, UserDTO.class);
        redisUtil.set(USER_INFO + user.getId(), userDTO, 1, TimeUnit.HOURS);

        Map<String, Object> result = new HashMap<>();
        result.put("accessToken", accessToken);
        result.put("refreshToken", refreshToken);
        result.put("user", userDTO);
        result.put("tokenType", "Bearer");
        result.put("expiresIn", 30 * 60);
        return Result.success(result);
    }

    /**
     * description TODO: 获取用户信息
     *
     * @param userId
     *            用户ID
     * @return 用户信息
     */
    @Override
    public Result getUserInfo(Long userId) {
        String key = USER_INFO + userId;
        Object cached = redisUtil.get(key);
        if (cached != null) {
            return Result.success(cached);
        }
        User user = getById(userId);
        if (user == null) {
            throw new ServiceException("用户不存在");
        }
        UserDTO userDTO = BeanConvertUtils.convert(user, UserDTO.class);
        redisUtil.set(key, userDTO, 1, TimeUnit.HOURS);
        return Result.success(userDTO);
    }

    /**
     * description TODO: 修改密码
     *
     * @param userId
     *            用户ID
     * @param oldPassword
     *            旧密码
     * @param newPassword
     *            新密码
     * @return 操作结果
     */
    @Override
    public Result updatePassword(Long userId, String oldPassword, String newPassword) {
        User user = getById(userId);
        if (user == null) {
            throw new ServiceException("用户不存在");
        }
        String md5OldPassword = DigestUtils.md5DigestAsHex(oldPassword.getBytes());
        if (!user.getPassword().equals(md5OldPassword)) {
            throw new ServiceException("原密码错误");
        }
        user.setPassword(DigestUtils.md5DigestAsHex(newPassword.getBytes()));
        updateById(user);
        redisUtil.delete(USER_INFO + userId);
        return Result.success("密码修改成功");
    }

    /**
     * description TODO: 退出登录
     *
     * @param token
     *            访问令牌
     * @return 操作结果
     */
    @Override
    public Result logout(String token) {
        if (token == null || token.isEmpty()) {
            return Result.success("退出登录成功：token 为空");
        }

        try {
            // 加入黑名单
            redisUtil.set(TOKEN_BLACKLIST + token, "1", 24, TimeUnit.HOURS);

            // 解析用户ID
            Claims claims = JwtUtil.parseToken(token);
            Long userId = JwtUtil.getUserIdFromClaims(claims);

            if (userId != null) {
                redisUtil.delete(REFRESH_TOKEN_KEY + userId);
                redisUtil.delete(USER_INFO + userId);
            }

        } catch (Exception e) {
            log.error("退出登录解析token失败", e);
        }

        return Result.success("退出登录成功");
    }

    /**
     * description TODO: 刷新访问令牌
     *
     * @param refreshToken
     *            刷新令牌
     * @return 新的访问令牌
     */
    @Override
    public Result refreshAccessToken(String refreshToken) {
        try {
            // 1. 验证刷新令牌
            Claims claims = JwtUtil.parseToken(refreshToken);
            Long userId = JwtUtil.getUserIdFromClaims(claims);
            if (userId == null) {
                return Result.error("刷新令牌无效");
            }
            String username = claims.get("username", String.class);

            // 2. 检查Redis中是否存在该刷新令牌
            String refreshTokenKey = REFRESH_TOKEN_KEY + userId;
            String storedRefreshToken = (String) redisUtil.get(refreshTokenKey);

            if (storedRefreshToken == null || !storedRefreshToken.equals(refreshToken)) {
                return Result.error("刷新令牌无效或已过期");
            }

            // 3. 生成新的访问令牌
            Map<String, Object> newClaims = new HashMap<>();
            newClaims.put("userId", userId);
            newClaims.put("username", username);

            String newAccessToken = JwtUtil.generateAccessToken(newClaims);

            Map<String, Object> result = new HashMap<>();
            result.put("accessToken", newAccessToken);
            result.put("tokenType", "Bearer");
            result.put("expiresIn", 30 * 60);

            return Result.success(result);

        } catch (Exception e) {
            log.error("刷新访问令牌失败", e);
            return Result.error("刷新令牌无效");
        }
    }
}

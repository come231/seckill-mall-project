package com.seckill.user.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.seckill.common.core.Result;
import com.seckill.common.exception.ServiceException;
import com.seckill.common.util.JwtUtil;
import com.seckill.common.util.RedisUtil;
import com.seckill.user.entity.SysAdmin;
import com.seckill.user.mapper.SysAdminMapper;
import com.seckill.user.service.SysAdminService;
import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.DigestUtils;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 管理员服务实现类
 * 处理管理员登录、信息查询等业务
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 管理员业务实现类
 */
@Slf4j
@Service
public class SysAdminServiceImpl extends ServiceImpl<SysAdminMapper, SysAdmin> implements SysAdminService {

    @Autowired
    private RedisUtil redisUtil;

    private static final String TOKEN_BLACKLIST = "token:blacklist:";
    private static final String REFRESH_TOKEN_KEY = "admin:refresh_token:";

    /**
     * description TODO: 管理员登录
     *
     * @param adminName
     *            管理员账号
     * @param password
     *            密码
     * @return 登录结果（包含token）
     */
    @Override
    public Result login(String adminName, String password) {
        LambdaQueryWrapper<SysAdmin> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(SysAdmin::getAdminName, adminName);
        SysAdmin admin = getOne(wrapper);

        if (admin == null) {
            throw new ServiceException("管理员账号不存在");
        }
        if (admin.getStatus() == 0) {
            throw new ServiceException("账号已被禁用");
        }

        String md5Password = DigestUtils.md5DigestAsHex(password.getBytes());
        if (!md5Password.equals(admin.getPassword())) {
            throw new ServiceException("密码错误");
        }

        // 生成访问令牌（30分钟）和刷新令牌（7天）
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", admin.getId());
        claims.put("username", admin.getAdminName());
        claims.put("role", "admin");

        String accessToken = JwtUtil.generateAccessToken(claims);
        String refreshToken = JwtUtil.generateRefreshToken(claims);

        // 存储刷新令牌到Redis，过期时间7天
        String refreshTokenKey = REFRESH_TOKEN_KEY + admin.getId();
        redisUtil.set(refreshTokenKey, refreshToken, 7, TimeUnit.DAYS);

        // 更新最后登录时间
        admin.setLastLoginTime(LocalDateTime.now());
        updateById(admin);

        // 返回结果
        Map<String, Object> result = new HashMap<>();
        result.put("accessToken", accessToken);
        result.put("refreshToken", refreshToken);
        result.put("admin", admin);
        result.put("tokenType", "Bearer");
        result.put("expiresIn", 30 * 60);
        return Result.success(result);
    }

    /**
     * description TODO: 获取管理员信息
     *
     * @param adminId
     *            管理员ID
     * @return 管理员信息
     */
    @Override
    public Result getAdminInfo(Long adminId) {
        SysAdmin admin = getById(adminId);
        if (admin == null) {
            throw new ServiceException("管理员不存在");
        }
        admin.setPassword(null);
        return Result.success(admin);
    }

    /**
     * description TODO: 修改密码
     *
     * @param adminId
     *            管理员ID
     * @param oldPassword
     *            旧密码
     * @param newPassword
     *            新密码
     * @return 操作结果
     */
    @Override
    public Result updatePassword(Long adminId, String oldPassword, String newPassword) {
        SysAdmin admin = getById(adminId);
        if (admin == null) {
            throw new ServiceException("管理员不存在");
        }
        String md5OldPassword = DigestUtils.md5DigestAsHex(oldPassword.getBytes());
        if (!md5OldPassword.equals(admin.getPassword())) {
            throw new ServiceException("原密码错误");
        }
        admin.setPassword(DigestUtils.md5DigestAsHex(newPassword.getBytes()));
        updateById(admin);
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
            return Result.success("退出成功");
        }

        // 1. 将访问令牌加入黑名单（24小时）
        redisUtil.set(TOKEN_BLACKLIST + token, "1", 24, TimeUnit.HOURS);

        // 2. 从Token中获取管理员信息，删除Redis中的刷新令牌
        try {
            Claims claims = JwtUtil.parseToken(token);
            Long adminId = claims.get("userId", Long.class);
            String refreshTokenKey = REFRESH_TOKEN_KEY + adminId;
            redisUtil.delete(refreshTokenKey);
        } catch (Exception e) {
            log.error("解析管理员Token失败", e);
        }

        return Result.success("退出成功");
    }
}

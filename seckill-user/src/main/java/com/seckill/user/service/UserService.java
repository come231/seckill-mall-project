package com.seckill.user.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.seckill.common.core.Result;
import com.seckill.common.dto.LoginDTO;
import com.seckill.user.entity.User;

/**
 * 用户服务接口
 * 定义用户相关的业务操作
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 用户业务接口
 */
public interface UserService extends IService<User> {

    /**
     * description TODO: 用户注册
     *
     * @param loginDTO
     *            登录DTO
     * @return 注册结果
     */
    Result register(LoginDTO loginDTO);

    /**
     * description TODO: 用户登录
     *
     * @param loginDTO
     *            登录DTO
     * @return 登录结果（包含token）
     */
    Result login(LoginDTO loginDTO);

    /**
     * description TODO: 获取用户信息
     *
     * @param userId
     *            用户ID
     * @return 用户信息
     */
    Result getUserInfo(Long userId);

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
    Result updatePassword(Long userId, String oldPassword, String newPassword);

    /**
     * description TODO: 退出登录
     *
     * @param token
     *            访问令牌
     * @return 操作结果
     */
    Result logout(String token);

    /**
     * description TODO: 刷新访问令牌
     *
     * @param refreshToken
     *            刷新令牌
     * @return 新的访问令牌
     */
    Result refreshAccessToken(String refreshToken);
}

package com.seckill.user.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.seckill.common.core.Result;
import com.seckill.user.entity.SysAdmin;

/**
 * 管理员服务接口
 * 定义管理员相关的业务操作
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 管理员业务接口
 */
public interface SysAdminService extends IService<SysAdmin> {

    /**
     * description TODO: 管理员登录
     *
     * @param adminName
     *            管理员账号
     * @param password
     *            密码
     * @return 登录结果（包含token）
     */
    Result login(String adminName, String password);

    /**
     * description TODO: 获取管理员信息
     *
     * @param adminId
     *            管理员ID
     * @return 管理员信息
     */
    Result getAdminInfo(Long adminId);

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
    Result updatePassword(Long adminId, String oldPassword, String newPassword);

    /**
     * description TODO: 退出登录
     *
     * @param token
     *            访问令牌
     * @return 操作结果
     */
    Result logout(String token);
}

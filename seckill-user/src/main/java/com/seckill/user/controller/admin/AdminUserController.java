package com.seckill.user.controller.admin;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.seckill.common.annotation.OpLog;
import com.seckill.common.core.Result;
import com.seckill.user.entity.User;
import com.seckill.user.service.UserService;
import javax.annotation.Resource;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/user")
public class AdminUserController {

    @Resource
    private UserService userService;

    @GetMapping("/list")
    public Result list(
                    @RequestParam(defaultValue = "1") Integer page,
                    @RequestParam(defaultValue = "10") Integer size) {
        // 分页
        Page<User> pageParam = new Page<>(page, size);
        Page<User> result = userService.lambdaQuery().orderByDesc(User::getCreateTime).page(pageParam);
        return Result.success(result);
    }

    @GetMapping("/{id}")
    public Result getById(@PathVariable Long id) {
        return Result.success(userService.getById(id));
    }

    @OpLog(module = "用户", action = "更新", desc = "修改用户状态")
    @PutMapping("/status/{id}")
    public Result updateStatus(@PathVariable Long id, @RequestParam Integer status) {
        User user = userService.getById(id);
        if (user == null) {
            return Result.error("用户不存在");
        }
        user.setStatus(status);
        userService.updateById(user);
        return Result.success("状态更新成功");
    }

    @OpLog(module = "用户", action = "删除", desc = "删除用户")
    @DeleteMapping("/{id}")
    public Result delete(@PathVariable Long id) {
        userService.removeById(id);
        return Result.success("删除成功");
    }
}

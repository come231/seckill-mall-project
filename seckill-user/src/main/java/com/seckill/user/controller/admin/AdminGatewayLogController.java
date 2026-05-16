package com.seckill.user.controller.admin;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.seckill.common.core.Result;
import com.seckill.user.entity.GatewayLog;
import com.seckill.user.service.GatewayLogService;
import java.time.LocalDateTime;
import javax.annotation.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/gateway-log")
public class AdminGatewayLogController {

    @Resource
    private GatewayLogService gatewayLogService;

    @GetMapping("/page")
    public Result<IPage<GatewayLog>> page(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size,
            @RequestParam(required = false) String requestPath,
            @RequestParam(required = false) String requestMethod,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String ip,
            @RequestParam(required = false) String messageKeyword,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime beginTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime) {
        IPage<GatewayLog> data =
                gatewayLogService.pageQuery(
                        page,
                        size,
                        requestPath,
                        requestMethod,
                        status,
                        userId,
                        ip,
                        messageKeyword,
                        beginTime,
                        endTime);
        return Result.success(data);
    }

    @DeleteMapping("/{id}")
    public Result<String> delete(@PathVariable Long id) {
        gatewayLogService.removeById(id);
        return Result.success("删除成功");
    }
}

package com.example.robot.controller;

import com.example.robot.common.Result;
import com.example.robot.service.KeyService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理密钥轮换接口(D4)。
 * 仅超级管理员可调用,鉴权头 X-Master-Key = robot.master-key(存于本地 local-keys.properties,不入库/不入仓)。
 * 轮换后旧共享钥立即作废;新钥明文仅在此返回一次,由超管分发给其它管理员。
 */
@RestController
@RequestMapping("/robot/admin-key")
public class RobotAdminKeyController {

    private static final String MASTER_HEADER = "X-Master-Key";

    private final KeyService keyService;

    public RobotAdminKeyController(KeyService keyService) {
        this.keyService = keyService;
    }

    /** 轮换生成新的共享管理密钥(旧钥作废)。 */
    @PostMapping("/generate")
    public Result<?> generate(@RequestHeader(value = MASTER_HEADER, required = false) String master,
                              @RequestBody(required = false) GenReq req) {
        if (!keyService.isMaster(master)) {
            return Result.error(403, "需要超级管理员引导密钥(X-Master-Key)");
        }
        Integer expireHours = req == null ? null : req.expireHours();
        KeyService.Rotated r = keyService.rotate(expireHours,
                req == null ? null : req.remark());
        return Result.ok(Map.of(
                "adminKey", r.adminKey(),
                "expireTime", r.expireTime() == null ? null : r.expireTime().toString()));
    }

    /** 当前有效共享钥摘要(不含明文)。 */
    @GetMapping("/status")
    public Result<?> status(@RequestHeader(value = MASTER_HEADER, required = false) String master) {
        if (!keyService.isMaster(master)) {
            return Result.error(403, "需要超级管理员引导密钥(X-Master-Key)");
        }
        return Result.ok(keyService.activeSummary());
    }

    public record GenReq(Integer expireHours, String remark) {
    }
}

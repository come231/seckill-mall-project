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

    /**
     * 引导密钥的配置摘要(免鉴权,只回"配没配"和打码提示,不含明文)。
     *
     * <p>故意开放:后台管理员在"到底该输哪把密钥"这件事上完全没有线索时,
     * 连求助都无从下手。这里只泄露"存在性"和首尾几位,换来的是可自助排查。</p>
     */
    @GetMapping("/config")
    public Result<?> config() {
        return Result.ok(keyService.publicConfig());
    }

    public record GenReq(Integer expireHours, String remark) {
    }
}

package com.example.robot.controller;

import com.example.robot.common.Result;
import com.example.robot.service.KbService;
import com.example.robot.service.KeyService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 知识库管理接口(D2,共享密钥鉴权;D4 起校验委托 {@link KeyService}:引导密钥或未过期共享钥)。
 * 所有接口需带请求头: X-Admin-Key(超级管理员引导密钥或有效共享密钥)。
 */
@RestController
@RequestMapping("/robot/knowledge")
public class KnowledgeAdminController {

    private static final String ADMIN_KEY_HEADER = "X-Admin-Key";

    private final KbService kbService;
    private final KeyService keyService;

    public KnowledgeAdminController(KbService kbService, KeyService keyService) {
        this.kbService = kbService;
        this.keyService = keyService;
    }

    private Result<Void> checkKey(String key) {
        if (!keyService.isAllowed(key)) {
            return Result.error(401, "管理密钥错误、已过期或未授权(X-Admin-Key)");
        }
        return null;
    }

    /** 列出知识文档源 */
    @GetMapping("/list")
    public Result<?> list(@RequestHeader(value = ADMIN_KEY_HEADER, required = false) String key) {
        Result<Void> denied = checkKey(key);
        return denied == null ? Result.ok(kbService.listDocs()) : denied;
    }

    /** 各来源文档统计(含总 chunk 数) */
    @GetMapping("/stats")
    public Result<?> stats(@RequestHeader(value = ADMIN_KEY_HEADER, required = false) String key) {
        Result<Void> denied = checkKey(key);
        return denied == null ? Result.ok(kbService.stats()) : denied;
    }

    /** 手工录入一篇文档 {title, content} */
    @PostMapping("/manual")
    public Result<?> manual(@RequestHeader(value = ADMIN_KEY_HEADER, required = false) String key,
                            @RequestBody(required = false) ManualReq req) {
        Result<Void> denied = checkKey(key);
        if (denied != null) {
            return denied;
        }
        if (req == null || req.title() == null || req.title().isBlank()
                || req.content() == null || req.content().isBlank()) {
            return Result.error("title 与 content 不能为空");
        }
        long id = kbService.ingest(req.title().trim(), KbService.SOURCE_MANUAL, null, req.content().trim());
        return Result.ok(Map.of("docId", id));
    }

    /** 删除文档(同步清向量) */
    @DeleteMapping("/{id}")
    public Result<?> delete(@RequestHeader(value = ADMIN_KEY_HEADER, required = false) String key,
                            @PathVariable long id) {
        Result<Void> denied = checkKey(key);
        if (denied != null) {
            return denied;
        }
        kbService.remove(id);
        return Result.ok(Map.of("deleted", true, "docId", id));
    }

    /** 载入 FAQ 种子(可重复执行,先清后写) */
    @PostMapping("/seed")
    public Result<?> seed(@RequestHeader(value = ADMIN_KEY_HEADER, required = false) String key) {
        Result<Void> denied = checkKey(key);
        if (denied != null) {
            return denied;
        }
        int n = kbService.seedFaq();
        return Result.ok(Map.of("seeded", n));
    }

    /** 商品知识全量同步(替换式) */
    @PostMapping("/sync/product")
    public Result<?> syncProduct(@RequestHeader(value = ADMIN_KEY_HEADER, required = false) String key) {
        Result<Void> denied = checkKey(key);
        if (denied != null) {
            return denied;
        }
        int n = kbService.syncProducts();
        return Result.ok(Map.of("synced", n));
    }

    public record ManualReq(String title, String content) {
    }
}

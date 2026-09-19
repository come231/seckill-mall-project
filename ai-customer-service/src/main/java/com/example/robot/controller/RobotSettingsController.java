package com.example.robot.controller;

import com.example.robot.common.Result;
import com.example.robot.config.ChatClientProvider;
import com.example.robot.config.RuntimeConfig;
import com.example.robot.config.RuntimeConfig.LlmConfig;
import com.example.robot.service.KeyService;
import com.example.robot.service.SettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 客服运行时配置接口(D5):模型(地址/密钥/模型名/温度)、RAG 召回、记忆窗口。
 *
 * <p>改前这些全写死在 application.yml,换 key 或调阈值都得改文件 + 重启。现在落 ai_setting 表,
 * 后台页面改完当轮生效——模型配置由 {@link ChatClientProvider} 按指纹重建,其余每次读缓存。</p>
 *
 * <p>鉴权沿用知识库那套 X-Admin-Key;api-key 只回显打码值,不回明文。</p>
 */
@RestController
@RequestMapping("/robot/settings")
public class RobotSettingsController {

    private static final Logger log = LoggerFactory.getLogger(RobotSettingsController.class);

    private static final String ADMIN_KEY_HEADER = "X-Admin-Key";

    /** 全部运行时配置键:用于「哪几项被后台覆盖过」的回显,以及「恢复默认」。 */
    private static final String[] ALL_KEYS = {
            RuntimeConfig.LLM_BASE_URL, RuntimeConfig.LLM_API_KEY,
            RuntimeConfig.LLM_MODEL, RuntimeConfig.LLM_TEMPERATURE,
            RuntimeConfig.RAG_TOP_K, RuntimeConfig.RAG_MIN_SCORE, RuntimeConfig.RAG_SHOW_SOURCE,
            RuntimeConfig.MEMORY_TOKEN_BUDGET, RuntimeConfig.MEMORY_SUMMARY_TOKENS,
            RuntimeConfig.MEMORY_SUMMARY_ENABLED};

    /**
     * 已废弃的配置键:不参与回显,但「恢复默认」时顺手清掉旧库残留。
     * 旧库里存着的 memory.window 若继续生效,会盖掉 token 预算,把记忆变回固定 N 条截断。
     */
    private static final String[] LEGACY_KEYS = {RuntimeConfig.MEMORY_WINDOW_LEGACY};

    private final SettingService settings;
    private final RuntimeConfig cfg;
    private final KeyService keyService;
    private final ChatClientProvider chatClientProvider;

    public RobotSettingsController(SettingService settings, RuntimeConfig cfg,
                                   KeyService keyService, ChatClientProvider chatClientProvider) {
        this.settings = settings;
        this.cfg = cfg;
        this.keyService = keyService;
        this.chatClientProvider = chatClientProvider;
    }

    private Result<Void> checkKey(String key) {
        if (key == null || key.isBlank()) {
            return Result.error(401, "未提供管理密钥:请在页面顶部输入 X-Admin-Key 后点「保存并加载」");
        }
        if (!keyService.isAllowed(key)) {
            return Result.error(401, "管理密钥不正确或已失效:请核对,或用超管引导密钥重新签发");
        }
        return null;
    }

    /** 当前生效配置(含"哪几项被后台覆盖过"和 yml 默认值,便于页面提示与恢复默认)。 */
    @GetMapping
    public Result<?> get(@RequestHeader(value = ADMIN_KEY_HEADER, required = false) String key) {
        Result<Void> denied = checkKey(key);
        if (denied != null) {
            return denied;
        }
        String apiKey = cfg.llmApiKey();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("baseUrl", cfg.llmBaseUrl());
        data.put("apiKeyMasked", RuntimeConfig.mask(apiKey));
        data.put("apiKeyConfigured", apiKey != null && !apiKey.isBlank());
        data.put("model", cfg.llmModel());
        data.put("temperature", cfg.llmTemperature());
        data.put("ragTopK", cfg.ragTopK());
        data.put("ragMinScore", cfg.ragMinScore());
        data.put("ragShowSource", cfg.ragShowSource());
        data.put("memoryTokenBudget", cfg.memoryTokenBudget());
        data.put("memorySummaryTokens", cfg.memorySummaryTokens());
        data.put("memorySummaryEnabled", cfg.memorySummaryEnabled());

        List<String> overridden = new ArrayList<>();
        for (String k : ALL_KEYS) {
            if (settings.isSet(k)) {
                overridden.add(k);
            }
        }
        data.put("overridden", overridden);
        return Result.ok(data);
    }

    /**
     * 保存配置。语义:**留空 = 恢复该项的 yml 默认值**(apiKey 例外,留空表示"不改"——
     * 页面上显示的是打码值,原样提交回来不该把 key 洗掉)。
     */
    @PostMapping
    public Result<?> save(@RequestHeader(value = ADMIN_KEY_HEADER, required = false) String key,
                          @RequestBody(required = false) SettingsReq req) {
        Result<Void> denied = checkKey(key);
        if (denied != null) {
            return denied;
        }
        if (req == null) {
            return Result.error("请求体不能为空");
        }
        if (req.temperature() != null && (req.temperature() < 0 || req.temperature() > 2)) {
            return Result.error("temperature 取值范围 0~2");
        }
        if (req.ragTopK() != null && (req.ragTopK() < 1 || req.ragTopK() > 20)) {
            return Result.error("检索召回条数取值范围 1~20");
        }
        if (req.ragMinScore() != null && (req.ragMinScore() < 0 || req.ragMinScore() > 1)) {
            return Result.error("相似度阈值取值范围 0~1");
        }
        if (req.memoryTokenBudget() != null && (req.memoryTokenBudget() < 0 || req.memoryTokenBudget() > 32000)) {
            return Result.error("记忆 token 预算取值范围 0~32000");
        }
        if (req.memorySummaryTokens() != null && (req.memorySummaryTokens() < 0 || req.memorySummaryTokens() > 4000)) {
            return Result.error("摘要 token 上限取值范围 0~4000");
        }
        if (req.memorySummaryTokens() != null && req.memoryTokenBudget() != null
                && req.memorySummaryTokens() > req.memoryTokenBudget()) {
            return Result.error("摘要 token 上限不应超过记忆 token 预算,否则近期消息会被摘要挤空");
        }

        settings.set(RuntimeConfig.LLM_BASE_URL, req.baseUrl(), "模型接口地址");
        settings.set(RuntimeConfig.LLM_MODEL, req.model(), "模型名");
        settings.set(RuntimeConfig.LLM_TEMPERATURE, num(req.temperature()), "采样温度");
        settings.set(RuntimeConfig.RAG_TOP_K, num(req.ragTopK()), "检索召回条数");
        settings.set(RuntimeConfig.RAG_MIN_SCORE, num(req.ragMinScore()), "检索相似度阈值");
        settings.set(RuntimeConfig.RAG_SHOW_SOURCE, num(req.ragShowSource()), "回答末尾标注引用来源");
        settings.set(RuntimeConfig.MEMORY_TOKEN_BUDGET, num(req.memoryTokenBudget()), "单会话注入的历史上下文 token 预算");
        settings.set(RuntimeConfig.MEMORY_SUMMARY_TOKENS, num(req.memorySummaryTokens()), "会话摘要最多占的 token 数");
        settings.set(RuntimeConfig.MEMORY_SUMMARY_ENABLED, num(req.memorySummaryEnabled()), "自动压缩旧消息为会话摘要");

        // apiKey:打码值/空串来回传说明用户没改,保持原样;真要清空请用 restore
        String apiKey = req.apiKey();
        if (apiKey != null && !apiKey.isBlank() && !RuntimeConfig.isMasked(apiKey)) {
            settings.set(RuntimeConfig.LLM_API_KEY, apiKey, "模型 API Key");
        }

        log.info("[setting] 后台更新配置完成,覆盖项={}", settings.all().keySet());
        return Result.ok(Map.of("saved", true, "overridden", settings.all().keySet()));
    }

    /**
     * 测试连接:用提交的(或当前生效的)配置真发一次对话,把连通性/鉴权问题当场暴露出来。
     * 不落库——改了还没保存也能先验证。
     */
    @PostMapping("/test")
    public Result<?> test(@RequestHeader(value = ADMIN_KEY_HEADER, required = false) String key,
                          @RequestBody(required = false) SettingsReq req) {
        Result<Void> denied = checkKey(key);
        if (denied != null) {
            return denied;
        }
        LlmConfig current = cfg.llm();
        String apiKey = (req == null || req.apiKey() == null || req.apiKey().isBlank()
                || RuntimeConfig.isMasked(req.apiKey())) ? current.apiKey() : req.apiKey().trim();
        LlmConfig probe = new LlmConfig(
                pick(req == null ? null : req.baseUrl(), current.baseUrl()),
                apiKey,
                pick(req == null ? null : req.model(), current.model()),
                (req == null || req.temperature() == null) ? current.temperature() : req.temperature());

        if (probe.apiKey() == null || probe.apiKey().isBlank()) {
            return Result.error("API Key 为空,请先填写后再测试");
        }
        long t0 = System.currentTimeMillis();
        try {
            String reply = chatClientProvider.forConfig(probe).prompt()
                    .user("请只回复四个字:连接正常")
                    .call()
                    .content();
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("ok", true);
            data.put("model", probe.model());
            data.put("costMs", System.currentTimeMillis() - t0);
            data.put("reply", reply == null ? "" : reply.trim());
            return Result.ok(data);
        } catch (Exception e) {
            log.warn("[setting] 测试连接失败 baseUrl={} model={} : {}", probe.baseUrl(), probe.model(), e.toString());
            // 失败原因原样带回:401 是 key 不对、连不上是地址/网络问题,用户需要看到区别
            return Result.error("测试失败(" + (System.currentTimeMillis() - t0) + "ms):" + rootMessage(e));
        }
    }

    /** 恢复全部运行时配置为 yml 默认(api-key 一并清除)。 */
    @PostMapping("/restore")
    public Result<?> restore(@RequestHeader(value = ADMIN_KEY_HEADER, required = false) String key) {
        Result<Void> denied = checkKey(key);
        if (denied != null) {
            return denied;
        }
        for (String k : ALL_KEYS) {
            settings.set(k, null, null);
        }
        for (String k : LEGACY_KEYS) {
            settings.set(k, null, null);
        }
        return Result.ok(Map.of("restored", true));
    }

    private static String pick(String submitted, String fallback) {
        return (submitted == null || submitted.isBlank()) ? fallback : submitted.trim();
    }

    private static String num(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String msg = t.getMessage();
        if (msg == null || msg.isBlank()) {
            msg = t.getClass().getSimpleName();
        }
        return msg.length() > 300 ? msg.substring(0, 300) + "…" : msg;
    }

    /** 后台表单提交体;字段为 null 或空串表示"该项恢复默认"。 */
    public record SettingsReq(String baseUrl, String apiKey, String model, Double temperature,
                              Integer ragTopK, Double ragMinScore, Boolean ragShowSource,
                              Integer memoryTokenBudget, Integer memorySummaryTokens,
                              Boolean memorySummaryEnabled) {
    }
}

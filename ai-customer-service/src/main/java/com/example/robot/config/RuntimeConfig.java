package com.example.robot.config;

import com.example.robot.service.SettingService;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * 运行时配置的唯一读取口:ai_setting 表(后台可改)> application.yml / local-keys.properties(默认)。
 *
 * <p>调用方一律走这里,不要直接读 {@link RobotProperties} 或 Environment——
 * 否则后台改完的参数会有地方不生效,变成"改了没用"的幽灵 bug。</p>
 */
@Component
public class RuntimeConfig {

    /** DeepSeek(OpenAI 兼容)接口地址 */
    public static final String LLM_BASE_URL = "llm.base-url";
    /** DeepSeek API Key */
    public static final String LLM_API_KEY = "llm.api-key";
    /** 模型名 */
    public static final String LLM_MODEL = "llm.model";
    /** 采样温度 */
    public static final String LLM_TEMPERATURE = "llm.temperature";
    /** 检索召回条数 */
    public static final String RAG_TOP_K = "rag.top-k";
    /** 检索相似度阈值 */
    public static final String RAG_MIN_SCORE = "rag.min-score";
    /** 是否在回答末尾标注引用来源 */
    public static final String RAG_SHOW_SOURCE = "rag.show-source";
    /** 单会话注入模型的历史上下文 token 预算(摘要 + 近期原文合计) */
    public static final String MEMORY_TOKEN_BUDGET = "memory.token-budget";
    /** 摘要最多占的 token 数 */
    public static final String MEMORY_SUMMARY_TOKENS = "memory.summary-tokens";
    /** 是否自动把挤出窗口的旧消息压缩进摘要 */
    public static final String MEMORY_SUMMARY_ENABLED = "memory.summary-enabled";
    /**
     * 【已废弃】单会话注入的最近消息条数。
     * 记忆改为按 token 预算裁剪后,「留几条」不再是可配项(调小它会直接盖掉预算,
     * 把记忆悄悄变回固定 N 条截断)。此键仅用于「恢复默认」时清理旧库里残留的行。
     */
    public static final String MEMORY_WINDOW_LEGACY = "memory.window";

    private final SettingService settings;
    private final RobotProperties props;
    private final Environment env;

    public RuntimeConfig(SettingService settings, RobotProperties props, Environment env) {
        this.settings = settings;
        this.props = props;
        this.env = env;
    }

    // ---------------- LLM ----------------

    public String llmBaseUrl() {
        return settings.get(LLM_BASE_URL, env.getProperty("spring.ai.openai.base-url", "https://api.deepseek.com"));
    }

    /** 明文 key,仅用于建客户端;对外展示一律用 {@link #mask(String)}。 */
    public String llmApiKey() {
        return settings.get(LLM_API_KEY, env.getProperty("spring.ai.openai.api-key", ""));
    }

    public String llmModel() {
        return settings.get(LLM_MODEL, env.getProperty("spring.ai.openai.chat.options.model", "deepseek-chat"));
    }

    public double llmTemperature() {
        Double d = env.getProperty("spring.ai.openai.chat.options.temperature", Double.class, 0.3);
        return settings.getDouble(LLM_TEMPERATURE, d == null ? 0.3 : d);
    }

    /** LLM 四项的当前取值快照。 */
    public LlmConfig llm() {
        return new LlmConfig(llmBaseUrl(), llmApiKey(), llmModel(), llmTemperature());
    }

    /**
     * LLM 配置指纹:值一变指纹就变,ChatClient 据此判断要不要重建。
     * 不落库、不打印,避免 key 泄进日志。
     */
    public String llmFingerprint() {
        LlmConfig c = llm();
        return c.baseUrl() + "|" + c.apiKey() + "|" + c.model() + "|" + c.temperature();
    }

    /** 是否在后台覆盖过模型配置(没覆盖就走 Spring AI 自动装配的 ChatClient,行为与改之前完全一致)。 */
    public boolean llmOverridden() {
        return settings.isSet(LLM_BASE_URL) || settings.isSet(LLM_API_KEY)
                || settings.isSet(LLM_MODEL) || settings.isSet(LLM_TEMPERATURE);
    }

    // ---------------- RAG / 记忆 ----------------

    public int ragTopK() {
        return settings.getInt(RAG_TOP_K, props.getRag().getTopK());
    }

    public double ragMinScore() {
        return settings.getDouble(RAG_MIN_SCORE, props.getRag().getMinScore());
    }

    public boolean ragShowSource() {
        return settings.getBool(RAG_SHOW_SOURCE, props.getRag().isShowSource());
    }

    /** 单会话注入模型的历史上下文总预算(token)。 */
    public int memoryTokenBudget() {
        return settings.getInt(MEMORY_TOKEN_BUDGET, props.getMemory().getTokenBudget());
    }

    /** 摘要最多占多少 token。 */
    public int memorySummaryTokens() {
        return settings.getInt(MEMORY_SUMMARY_TOKENS, props.getMemory().getSummaryTokens());
    }

    public boolean memorySummaryEnabled() {
        return settings.getBool(MEMORY_SUMMARY_ENABLED, props.getMemory().isSummaryEnabled());
    }

    /** 记忆注入参数快照:读一次配置用一轮,token 预算/摘要预算一起带上,避免逐个读出现新旧混用。 */
    public MemoryPolicy memoryPolicy() {
        return new MemoryPolicy(memoryTokenBudget(), memorySummaryTokens(), memorySummaryEnabled());
    }

    // ---------------- 工具方法 ----------------

    /** 打码:sk-38a7ecc3...36f9 → sk-38a7****36f9;太短则整体隐藏。 */
    public static String mask(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String v = raw.trim();
        if (v.length() <= 10) {
            return "****";
        }
        return v.substring(0, 6) + "****" + v.substring(v.length() - 4);
    }

    /** 打码值是否原样回传(前端没改密钥时会把这个占位串再提交回来)。 */
    public static boolean isMasked(String value) {
        return value != null && value.contains("****");
    }

    /** LLM 配置快照。 */
    public record LlmConfig(String baseUrl, String apiKey, String model, double temperature) {
    }

    /**
     * 记忆注入参数快照。
     *
     * @param tokenBudget    摘要 + 近期原文合计的 token 预算
     * @param summaryTokens  摘要最多占的 token 数
     * @param summaryEnabled 是否自动折叠旧消息为摘要
     */
    public record MemoryPolicy(int tokenBudget, int summaryTokens, boolean summaryEnabled) {
    }
}

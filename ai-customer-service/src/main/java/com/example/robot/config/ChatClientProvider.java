package com.example.robot.config;

import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * ChatClient 提供者:让后台改的模型配置能<b>免重启生效</b>。
 *
 * <p>为什么不能只注入一个 ChatClient:Spring AI 的 apiKey 挂在 {@link OpenAiApi} 上,
 * 而 ChatModel 在启动时就把 api-key / base-url 焊死了,ChatClient 又是基于它 build 的。
 * 想改 key 只能重建整条链,所以这里按「配置指纹」缓存并重建。</p>
 *
 * <ul>
 *   <li>后台没覆盖任何模型配置 → 走 Spring AI 自动装配的 Builder(工具由 ChatClientCustomizer 挂上),
 *       行为与改造前完全一致,不引入任何回归风险;</li>
 *   <li>覆盖了 → 自己组装 OpenAiApi + OpenAiChatModel + ChatClient,并手动挂上业务工具。</li>
 * </ul>
 *
 * <p>指纹不一致才重建,正常请求路径上就是一次字符串比较。</p>
 */
@Component
public class ChatClientProvider {

    private static final Logger log = LoggerFactory.getLogger(ChatClientProvider.class);

    private final ObjectProvider<ChatClient.Builder> defaultBuilder;
    private final ToolCallbackProvider robotTools;
    private final RuntimeConfig cfg;
    /**
     * 观测注册表(监控用)。用 {@code ObjectProvider} 而不是直接注入:actuator 是可选的,
     * 缺了它服务照样该能跑——不该因为「没装监控」就让整个客服起不来。这与
     * {@code ChromaVectorStoreAutoConfiguration} 取 ObservationRegistry 的方式也一致。
     */
    private final ObjectProvider<ObservationRegistry> observationRegistry;

    private volatile ChatClient cached;
    private volatile String cachedFingerprint;
    private volatile ChatClient plainCached;
    private volatile String plainFingerprint;

    public ChatClientProvider(ObjectProvider<ChatClient.Builder> defaultBuilder,
                              ToolCallbackProvider robotTools, RuntimeConfig cfg,
                              ObjectProvider<ObservationRegistry> observationRegistry) {
        this.defaultBuilder = defaultBuilder;
        this.robotTools = robotTools;
        this.cfg = cfg;
        this.observationRegistry = observationRegistry;
    }

    /** 取当前生效的 ChatClient(配置变了会自动换成新的)。 */
    public ChatClient get() {
        String fingerprint = cfg.llmFingerprint();
        ChatClient client = cached;
        if (client != null && fingerprint.equals(cachedFingerprint)) {
            return client;
        }
        synchronized (this) {
            if (cached == null || !fingerprint.equals(cachedFingerprint)) {
                cached = build();
                cachedFingerprint = fingerprint;
                log.info("[llm] ChatClient 已重建:model={} baseUrl={} overridden={}",
                        cfg.llmModel(), cfg.llmBaseUrl(), cfg.llmOverridden());
            }
            return cached;
        }
    }

    /**
     * <b>不带业务工具</b>的精简客户端,给摘要压缩这类内部调用用。
     *
     * <p>为什么不能复用 {@link #get()}:那条链上挂着订单/商品/转人工工具,摘要请求一旦被模型理解成
     * 「用户想查订单」就会真去查一遍业务库。内部任务不给工具,是最省事的隔离。</p>
     */
    public ChatClient plain() {
        String fingerprint = "plain|" + cfg.llmFingerprint();
        ChatClient client = plainCached;
        if (client != null && fingerprint.equals(plainFingerprint)) {
            return client;
        }
        synchronized (this) {
            if (plainCached == null || !fingerprint.equals(plainFingerprint)) {
                plainCached = ChatClient.builder(model(cfg.llm())).build();
                plainFingerprint = fingerprint;
                log.info("[llm] 内部调用 ChatClient(无工具)已重建:model={}", cfg.llmModel());
            }
            return plainCached;
        }
    }

    /**
     * 用给定配置临时构建一个 ChatClient(不落库、不进缓存),供后台「测试连接」用。
     * 改动还没保存时也要能验证,不然用户只能"先保存再试错"。
     */
    public ChatClient forConfig(RuntimeConfig.LlmConfig llm) {
        return ChatClient.builder(model(llm)).defaultToolCallbacks(robotTools).build();
    }

    /** 按一份模型配置组装模型(带工具与不带工具的客户端都从这里出,避免两处配置漂移)。 */
    private OpenAiChatModel model(RuntimeConfig.LlmConfig llm) {
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(llm.baseUrl())
                .apiKey(llm.apiKey())
                .build();
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(llm.model())
                .temperature(llm.temperature())
                .build();
        // observationRegistry 这一行是监控能不能出数的关键,别当成可有可无的样板删掉:
        // Spring AI 的观测是在 ChatModel 内部发的,而这里是用 Builder 手工建的模型,
        // 不带 registry 就等于这条链路上永远不发观测。默认(未覆盖配置)那条路走的是自动装配的
        // Builder,registry 是自动装配塞进去的——所以「没改过配置时有指标、后台改一次配置后
        // 指标全部消失」,而且两条路的代码看着都正常,极难排查。补这一行把两条路拉平。
        return OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(options)
                .observationRegistry(observationRegistry())
                .build();
    }

    /** 取观测注册表;actuator 缺席(没接监控)时返回 NOOP,只丢指标不影响功能。 */
    private ObservationRegistry observationRegistry() {
        ObservationRegistry registry = observationRegistry.getIfAvailable();
        return registry == null ? ObservationRegistry.NOOP : registry;
    }

    private ChatClient build() {
        if (!cfg.llmOverridden()) {
            // 没覆盖:沿用自动装配链路(含 ToolConfig 的 ChatClientCustomizer)
            return defaultBuilder.getObject().build();
        }
        return forConfig(cfg.llm());
    }
}

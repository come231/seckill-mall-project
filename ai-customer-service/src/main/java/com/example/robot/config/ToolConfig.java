package com.example.robot.config;

import com.example.robot.tool.ExternalDescriptionToolCallback;
import com.example.robot.tool.OrderTool;
import com.example.robot.tool.ProductTool;
import com.example.robot.tool.TransferTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientCustomizer;
import org.springframework.ai.tool.StaticToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 把各 Skill 组件上的 @Tool 方法注册成模型可调用的函数(Skill 化装配)。
 *
 * <p>要点:Spring AI 1.1.8 的 Boot <b>不会</b>自动把 ToolCallbackProvider 塞进 ChatClient
 * (只有 ChatClientCustomizer 会被装配),因此必须用一个 ChatClientCustomizer 显式挂上 provider。</p>
 *
 * <p>装配链(保证模型可见描述来自外部 md,零漂移):</p>
 * <ol>
 *   <li>MethodToolCallbackProvider 反射扫描三个 Skill 组件(order/product/transfer)的 @Tool 方法,
 *       生成 schema(名字+参数 schema 由此处唯一决定);</li>
 *   <li>对每个回调按 {@link SkillDocs}(classpath:skills/&lt;工具名&gt;.md)覆盖 description;
 *       未配 md 的工具打 warn 并保留注解描述;</li>
 *   <li>暴露的 provider 供 ChatClient 默认挂载,同时供 PromptService 自动生成「可用工具」清单。</li>
 * </ol>
 */
@Configuration
public class ToolConfig {

    private static final Logger log = LoggerFactory.getLogger(ToolConfig.class);

    /** 注册并装配客服 Skill 工具:描述以 skills/*.md 外置为准。 */
    @Bean
    public ToolCallbackProvider robotTools(OrderTool orderTool, ProductTool productTool,
                                           TransferTool transferTool, SkillDocs skillDocs) {
        ToolCallback[] raw = MethodToolCallbackProvider.builder()
                .toolObjects(orderTool, productTool, transferTool)
                .build()
                .getToolCallbacks();

        List<ToolCallback> callbacks = new ArrayList<>(raw.length);
        for (ToolCallback cb : raw) {
            String name = cb.getToolDefinition().name();
            Optional<SkillDocs.SkillDoc> doc = skillDocs.byToolName(name);
            if (doc.isPresent() && doc.get().description() != null) {
                callbacks.add(new ExternalDescriptionToolCallback(cb, doc.get().description()));
                log.info("[tool] 工具 {} 描述来自 skills/{}.md", name, name);
            } else {
                log.warn("[tool] 工具 {} 未配置 skills/ 文档(或描述为空),模型侧将使用 @Tool 注解描述", name);
                callbacks.add(cb);
            }
        }
        return new StaticToolCallbackProvider(callbacks.toArray(new ToolCallback[0]));
    }

    /** 让所有 ChatClient.Builder 都默认带上业务工具。 */
    @Bean
    public ChatClientCustomizer toolAwareChatClientCustomizer(ToolCallbackProvider robotTools) {
        return (ChatClient.Builder builder) -> builder.defaultToolCallbacks(robotTools);
    }
}

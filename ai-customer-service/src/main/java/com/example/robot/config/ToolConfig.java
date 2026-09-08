package com.example.robot.config;

import com.example.robot.tool.CustomerTools;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientCustomizer;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 把 @Tool 方法注册成模型可调用的函数(D3)。
 *
 * <p>要点:Spring AI 1.1.8 的 Boot <b>不会</b>自动把 ToolCallbackProvider 塞进 ChatClient
 * (只有 ChatClientCustomizer 会被装配),因此必须用一个 ChatClientCustomizer 显式挂上 provider。
 * 之后模型决定调用时,由框架执行对应 Java 方法并把结果回填给模型再生成最终回答。</p>
 */
@Configuration
public class ToolConfig {

    @Bean
    public ToolCallbackProvider robotTools(CustomerTools tools) {
        return MethodToolCallbackProvider.builder().toolObjects(tools).build();
    }

    /** 让所有 ChatClient.Builder 都默认带上业务工具。 */
    @Bean
    public ChatClientCustomizer toolAwareChatClientCustomizer(ToolCallbackProvider robotTools) {
        return (ChatClient.Builder builder) -> builder.defaultToolCallbacks(robotTools);
    }
}

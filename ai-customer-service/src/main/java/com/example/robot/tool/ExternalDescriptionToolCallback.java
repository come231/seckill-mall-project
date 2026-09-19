package com.example.robot.tool;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.ai.tool.definition.ToolDefinition;

/**
 * 装饰器:仅替换模型侧可见的工具 description(name / inputSchema 原样保留,由 @Tool 注解反射生成),
 * 执行与 ToolContext 语义原样委托给被装饰的 {@link ToolCallback}。
 *
 * <p>用途:把工具描述从 {@code @Tool(description=…)} 里解耦到外部 md({@code skills/<工具名>.md}),
 * 免改代码即可调 skill 的模型可见描述。</p>
 */
public final class ExternalDescriptionToolCallback implements ToolCallback {

    private final ToolCallback delegate;
    private final ToolDefinition definition;

    public ExternalDescriptionToolCallback(ToolCallback delegate, String description) {
        this.delegate = delegate;
        ToolDefinition src = delegate.getToolDefinition();
        this.definition = DefaultToolDefinition.builder()
                .name(src.name())
                .description(description)
                .inputSchema(src.inputSchema())
                .build();
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return definition;
    }

    @Override
    public String call(String functionArguments) {
        return delegate.call(functionArguments);
    }

    @Override
    public String call(String functionArguments, ToolContext toolContext) {
        return delegate.call(functionArguments, toolContext);
    }
}

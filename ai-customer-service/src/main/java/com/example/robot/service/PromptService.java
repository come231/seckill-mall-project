package com.example.robot.service;

import com.example.robot.config.SkillDocs;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 系统提示词装配服务(Skill 化/外置化的核心)。
 *
 * <p>把「会变的文本」全部从代码移到 classpath 资源,代码只负责拼装顺序:</p>
 * <ol>
 *   <li>{@code prompt/base.md} —— 人格/铁律/输出规范(不再含任何工具名);</li>
 *   <li>【可用工具】 —— 由实际注册的 {@link ToolCallback} 自动生成(名字列表),零手写、零漂移;</li>
 *   <li>【技能使用指南】 —— 来自 {@code skills/*.md} 正文,注入各工具的触发规则/few-shot/话术。</li>
 * </ol>
 * base / 能力清单 / 指南三段与单个会话无关,启动时算好缓存;每次请求的「最近对话」与「参考资料」
 * 仍由调用方(controller)动态拼接。
 */
@Service
public class PromptService {

    private static final Logger log = LoggerFactory.getLogger(PromptService.class);

    private static final String BASE_PROMPT_RESOURCE = "prompt/base.md";
    private static final String SUMMARY_PROMPT_RESOURCE = "prompt/summary.md";

    private final ToolCallbackProvider robotTools;
    private final SkillDocs skillDocs;

    private String basePrompt;
    private String capabilitySection = "";
    private String guidanceSection = "";
    private String summaryPrompt = "";

    public PromptService(ToolCallbackProvider robotTools, SkillDocs skillDocs) {
        this.robotTools = robotTools;
        this.skillDocs = skillDocs;
    }

    @PostConstruct
    void init() throws IOException {
        this.basePrompt = loadBasePrompt();
        this.capabilitySection = buildCapabilitySection();
        this.guidanceSection = buildGuidanceSection();
        this.summaryPrompt = loadText(SUMMARY_PROMPT_RESOURCE);
        log.info("[prompt] base 已加载({} 字),可用工具段 [{}],技能指南段 [{}],摘要段 [{}]",
                basePrompt.length(),
                capabilitySection.isEmpty() ? "空" : capabilitySection.length() + " 字",
                guidanceSection.isEmpty() ? "空" : guidanceSection.length() + " 字",
                summaryPrompt.isEmpty() ? "空" : summaryPrompt.length() + " 字");
    }

    /** 人格/铁律/输出规范,来自 classpath:prompt/base.md。 */
    public String basePrompt() {
        return basePrompt;
    }

    /** 【可用工具】段(已注册工具名列表,自动生成)。空串表示无工具。 */
    public String capabilitySection() {
        return capabilitySection;
    }

    /** 【技能使用指南】段(skills/*.md 正文拼接)。空串表示无指南。 */
    public String guidanceSection() {
        return guidanceSection;
    }

    /** 会话摘要压缩用的系统提示,来自 classpath:prompt/summary.md。 */
    public String summaryPrompt() {
        return summaryPrompt;
    }

    private String loadBasePrompt() throws IOException {
        ClassPathResource r = new ClassPathResource(BASE_PROMPT_RESOURCE);
        if (!r.exists()) {
            throw new IllegalStateException("缺少 classpath:" + BASE_PROMPT_RESOURCE + ",请确认提示词外置文件存在");
        }
        try (InputStream in = r.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
        }
    }

    /** 读一个可选的提示词资源;不存在返回空串(该功能降级,不影响主流程启动)。 */
    private String loadText(String resource) {
        ClassPathResource r = new ClassPathResource(resource);
        if (!r.exists()) {
            log.warn("[prompt] 缺少 classpath:{},相关功能降级", resource);
            return "";
        }
        try (InputStream in = r.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            log.warn("[prompt] 读取 {} 失败: {}", resource, e.toString());
            return "";
        }
    }

    /** 从实际注册的 ToolCallback 生成「可用工具」清单,保证与模型可见 schema 一致。 */
    private String buildCapabilitySection() {
        ToolCallback[] callbacks = robotTools.getToolCallbacks();
        if (callbacks == null || callbacks.length == 0) {
            return "";
        }
        List<String> names = new ArrayList<>(callbacks.length);
        for (ToolCallback cb : callbacks) {
            names.add(cb.getToolDefinition().name());
        }
        return "【可用工具】以下工具已由系统注册,涉及订单/商品/转人工等业务时先调用工具拿真实结果,再作答:"
                + String.join("、", names);
    }

    /** 把各 skill md 正文(触发规则/few-shot/话术)拼成「技能使用指南」。 */
    private String buildGuidanceSection() {
        StringBuilder sb = new StringBuilder("【技能使用指南】以下为各工具更细的调用规则与话术,遵循执行:");
        int n = 0;
        for (SkillDocs.SkillDoc doc : skillDocs.all()) {
            if (doc.guidance() == null || doc.guidance().isBlank()) {
                continue;
            }
            sb.append("\n\n[").append(doc.toolName()).append("]\n").append(doc.guidance());
            n++;
        }
        return n == 0 ? "" : sb.toString();
    }
}

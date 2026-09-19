package com.example.robot.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 客服 Skill 文档加载器:启动时扫描 classpath:skills/*.md,按「文件名 = 工具函数名」建立索引。
 *
 * <p>md 格式约定(无 YAML 依赖,手写友好):</p>
 * <pre>
 * ---
 * description: &lt;模型侧 function-calling schema 的 description,1-3 句&gt;
 * ---
 * ## 使用指南
 * &lt;正文:触发规则 / few-shot / 话术,由 {@link com.example.robot.service.PromptService} 注入 system prompt&gt;
 * </pre>
 * 解析结果:description 供 {@link com.example.robot.tool.ExternalDescriptionToolCallback} 覆盖模型看到的
 * 工具描述;正文供 PromptService 拼「技能使用指南」。两者都在资源目录里,调 skill 行为免改代码。
 */
@Component
public class SkillDocs {

    private static final Logger log = LoggerFactory.getLogger(SkillDocs.class);

    private static final String PATTERN = "classpath*:skills/*.md";

    /** 工具函数名 → 文档。 */
    private final Map<String, SkillDoc> docs = new LinkedHashMap<>();

    /** 一个工具对应一个 md 的描述/指南。description 为空则调用方回落注解描述。 */
    public record SkillDoc(String toolName, String description, String guidance) {
    }

    @PostConstruct
    void load() throws IOException {
        Resource[] resources = new PathMatchingResourcePatternResolver().getResources(PATTERN);
        for (Resource r : resources) {
            String filename = r.getFilename();
            if (filename == null || !filename.endsWith(".md")) {
                continue;
            }
            String toolName = filename.substring(0, filename.length() - 3);
            String content;
            try (InputStream in = r.getInputStream()) {
                content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            docs.put(toolName, parse(toolName, content));
        }
        log.info("[skill] 已加载 {} 个 skill 文档:{}", docs.size(), docs.keySet());
    }

    private static SkillDoc parse(String toolName, String raw) {
        String c = raw.trim();
        String description = null;
        String body;
        if (c.startsWith("---")) {
            int second = c.indexOf("\n---", 3);
            if (second > 0) {
                String fm = c.substring(3, second);
                body = c.substring(second + 4).trim();
                for (String line : fm.split("\n")) {
                    String t = line.trim();
                    if (t.startsWith("description:")) {
                        description = t.substring("description:".length()).trim();
                    }
                }
            } else {
                body = c.substring(3).trim();
            }
        } else {
            body = c;
        }
        if (description == null || description.isEmpty()) {
            description = null;
        }
        if (body == null || body.isEmpty()) {
            body = null;
        }
        return new SkillDoc(toolName, description, body);
    }

    /** 按工具函数名取文档;无则空。 */
    public Optional<SkillDoc> byToolName(String toolName) {
        return Optional.ofNullable(docs.get(toolName));
    }

    /** 全部已加载 skill 文档(按文件名序)。 */
    public Iterable<SkillDoc> all() {
        return docs.values();
    }
}

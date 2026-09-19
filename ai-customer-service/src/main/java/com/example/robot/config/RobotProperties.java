package com.example.robot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 机器人业务配置,读取 application.yml 的 robot.*(master-key 存于本地 local-keys.properties,不入库)。
 * <ul>
 *   <li>master-key: 超级管理员引导密钥(X-Master-Key),仅用于轮换共享管理密钥;知识接口同时接受它</li>
 *   <li>rag: 检索召回与 embedding 参数</li>
 *   <li>jwt: 商城 access token 验签密钥(查「本账户订单」时用)</li>
 * </ul>
 */
@Data
@Component
@ConfigurationProperties(prefix = "robot")
public class RobotProperties {

    /** 超级管理员引导密钥(由 local-keys.properties 提供,不入库/不入仓);知识接口亦接受该钥 */
    private String masterKey;

    /** 共享管理密钥默认有效期(小时);调用方不传时使用;0 表示不过期 */
    private int keyDefaultExpireHours = 24;

    private Rag rag = new Rag();

    private Memory memory = new Memory();

    private Jwt jwt = new Jwt();

    /**
     * 商城 JWT 验签配置(客服要查「本账户订单」,身份来自前端带来的商城 access token)。
     *
     * <p>{@code secret} 必须与 {@code seckill-common/.../util/JwtUtil.java} 里的 SECRET_STRING 完全一致,
     * 且存于本地 local-keys.properties(不入库)。两者之间没有编译期关联,轮换时必须同步改。</p>
     */
    @Data
    public static class Jwt {
        /** HS256 密钥;留空视为未配置,客服降级为「只能匿名对话」,订单类工具一律要求登录 */
        private String secret;
    }

    @Data
    public static class Rag {
        /** 检索召回条数 */
        private int topK = 3;
        /** 相似度阈值,低于该值的片段视为未命中 */
        private double minScore = 0.6;
        /** 是否启用 bge-small-zh(需模型文件存在) */
        private boolean bgeEnabled = true;
        /** bge onnx 模型 classpath 资源 */
        private String bgeModel = "classpath:models/bge-small-zh-v1.5/model.onnx";
        /** bge tokenizer classpath 资源 */
        private String bgeTokenizer = "classpath:models/bge-small-zh-v1.5/tokenizer.json";
        /** 命中资料时是否让模型在回答末尾标注引用来源(溯源演示)。默认关;答辩/演示可开 true */
        private boolean showSource = false;
    }

    /**
     * 上下文记忆:按 <b>token 预算</b>从最新消息往前累加,而不是固定取 N 条。
     * 被挤出窗口的旧消息由 SummaryService 压缩进 ai_session.summary。
     */
    @Data
    public static class Memory {
        /** 一次对话注入模型的历史上下文总预算(token):摘要 + 近期原文一起算 */
        private int tokenBudget = 2000;
        /** 摘要最多占多少 token(超出按 token 边界从头部裁掉,保尾部) */
        private int summaryTokens = 400;
        /** 是否在每轮结束后把挤出窗口的旧消息压缩进摘要 */
        private boolean summaryEnabled = true;
    }
}

package com.example.robot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 机器人业务配置,读取 application.yml 的 robot.*(master-key 存于本地 local-keys.properties,不入库)。
 * <ul>
 *   <li>master-key: 超级管理员引导密钥(X-Master-Key),仅用于轮换共享管理密钥;知识接口同时接受它</li>
 *   <li>rag: 检索召回与 embedding 参数</li>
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
    }

    @Data
    public static class Memory {
        /** 单会话注入给模型的最近消息条数(窗口,控 token) */
        private int window = 8;
    }
}

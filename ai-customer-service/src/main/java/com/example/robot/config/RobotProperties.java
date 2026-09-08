package com.example.robot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 机器人业务配置,读取 application.yml 的 robot.*。
 * <ul>
 *   <li>admin-key: 知识库管理接口共享密钥(X-Admin-Key)</li>
 *   <li>rag: 检索召回与 embedding 参数</li>
 * </ul>
 */
@Data
@Component
@ConfigurationProperties(prefix = "robot")
public class RobotProperties {

    /** 管理端共享密钥 */
    private String adminKey;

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

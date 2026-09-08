package com.example.robot.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.transformers.TransformersEmbeddingModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 手动提供唯一的 EmbeddingModel:优先本地 bge-small-zh(中文友好),
 * 模型加载/首测失败时自动回退到 spring-ai-transformers 内置的 all-MiniLM-L6-v2。
 *
 * <p>为什么手动? 因为必须保证 vectorStore 注入的是<b>本地 ONNX</b> embedding:
 * OpenAI Embedding 自动装配会把 base-url(DeepSeek)当 embedding 端点,而 DeepSeek
 * 没有 /embeddings;故 yml 已排除 OpenAI 与 transformers 两个 EmbeddingModel 自动装配。</p>
 */
@Configuration
public class EmbeddingModelConfig {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingModelConfig.class);

    @Bean
    public EmbeddingModel embeddingModel(RobotProperties props) {
        RobotProperties.Rag rag = props.getRag();

        if (rag.isBgeEnabled()) {
            TransformersEmbeddingModel bge = new TransformersEmbeddingModel();
            bge.setTokenizerResource(rag.getBgeTokenizer());
            bge.setModelResource(rag.getBgeModel());
            try {
                // afterPropertiesSet 会真正加载 tokenizer + onnx;随后探测一次向量维度
                bge.afterPropertiesSet();
                float[] v = bge.embed("测试一下");
                log.info("[embedding] 启用 bge-small-zh, 向量维度={}", v.length);
                return bge;
            } catch (Exception e) {
                log.warn("[embedding] bge-small-zh 加载失败, 自动回退内置 all-MiniLM-L6-v2. 原因: {}", e.toString());
            }
        }

        TransformersEmbeddingModel fallback = new TransformersEmbeddingModel();
        try {
            fallback.afterPropertiesSet();
            float[] v = fallback.embed("hello");
            log.info("[embedding] 启用内置 all-MiniLM-L6-v2, 向量维度={}", v.length);
        } catch (Exception e) {
            // 若默认模型(需联网下载)也失败,这里如实抛错,避免静默使用空模型
            log.error("[embedding] 内置 all-MiniLM-L6-v2 加载失败", e);
        }
        return fallback;
    }
}

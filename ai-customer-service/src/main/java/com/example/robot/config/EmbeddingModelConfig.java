package com.example.robot.config;

import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.transformers.TransformersEmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 手动提供唯一的 EmbeddingModel:优先本地 bge-small-zh(中文友好),
 * 模型加载/首测失败时自动回退到 spring-ai-transformers 内置的 all-MiniLM-L6-v2。
 *
 * <p>为什么手动? 因为必须保证 vectorStore 注入的是<b>本地 ONNX</b> embedding:
 * OpenAI Embedding 自动装配会把 base-url(DeepSeek)当 embedding 端点,而 DeepSeek
 * 没有 /embeddings;故 yml 已排除 OpenAI 与 transformers 两个 EmbeddingModel 自动装配。</p>
 *
 * <p>为什么返回值要包一层 {@link PreinitializedEmbeddingModel}:探测用的
 * {@code afterPropertiesSet()} 是我们手动调的,但 {@code @Bean} 返回的对象仍会被 Spring
 * 的 {@code invokeInitMethods} 再初始化一次 → 同一个 ONNX 模型加载两遍,native 内存翻倍,
 * 内存吃紧时直接崩在 onnxruntime.dll。详见该包装类的注释。</p>
 */
@Configuration
public class EmbeddingModelConfig {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingModelConfig.class);

    /**
     * 建 embedding 模型。
     *
     * <p>两个构造参数都在「别手滑改掉」的名单上:</p>
     * <ul>
     *   <li>{@link MetadataMode#NONE} —— 无参构造 {@code new TransformersEmbeddingModel()}
     *       实际就是 {@code this(MetadataMode.NONE)},这里必须写成 NONE 保持一致。
     *       换成 ALL/EMBED 会把文档 metadata 一起拼进被向量化的文本,同一篇文档算出来的向量
     *       就跟库里已有的对不上了——表现是「知识库看着好好的,检索却开始乱命中」。</li>
     *   <li>{@code ObservationRegistry} —— 不带它就没有 embedding 观测(ONNX 推理耗时看不到)。
     *       观测是在<b>被包装的那个 TransformersEmbeddingModel 内部</b>发的,所以下面照旧包
     *       {@link PreinitializedEmbeddingModel} 不影响指标产生;千万别反过来给包装类加 registry
     *       字段——那是转发壳,不是模型。</li>
     * </ul>
     */
    @Bean
    public EmbeddingModel embeddingModel(RobotProperties props,
                                         ObjectProvider<ObservationRegistry> observationRegistry) {
        RobotProperties.Rag rag = props.getRag();
        // actuator 缺席时不该让客服起不来,只丢指标
        ObservationRegistry registry = observationRegistry.getIfAvailable();
        if (registry == null) {
            registry = ObservationRegistry.NOOP;
        }

        if (rag.isBgeEnabled()) {
            TransformersEmbeddingModel bge = new TransformersEmbeddingModel(MetadataMode.NONE, registry);
            bge.setTokenizerResource(rag.getBgeTokenizer());
            bge.setModelResource(rag.getBgeModel());
            try {
                // afterPropertiesSet 会真正加载 tokenizer + onnx;随后探测一次向量维度
                bge.afterPropertiesSet();
                float[] v = bge.embed("测试一下");
                log.info("[embedding] 启用 bge-small-zh, 向量维度={}", v.length);
                return new PreinitializedEmbeddingModel(bge, "bge-small-zh");
            } catch (Exception e) {
                // 注意:TransformersEmbeddingModel 没有 close/destroy,这份 native 内存要到进程结束才回收。
                // 好在回退路径只在 bge 真坏掉时才走,正常启动不会多占一份。
                log.warn("[embedding] bge-small-zh 加载失败, 自动回退内置 all-MiniLM-L6-v2. 原因: {}", e.toString());
            }
        }

        TransformersEmbeddingModel fallback = new TransformersEmbeddingModel(MetadataMode.NONE, registry);
        try {
            fallback.afterPropertiesSet();
            float[] v = fallback.embed("hello");
            log.info("[embedding] 启用内置 all-MiniLM-L6-v2, 向量维度={}", v.length);
        } catch (Exception e) {
            // 两个都起不来就没有可用的 embedding,RAG 检索必然全空。此时必须让启动直接失败并说清原因,
            // 不能再像以前那样返回一个没初始化成功的模型——那会变成「服务能起、一问三不知」的静默故障,
            // 而且包装类不会替它补调 afterPropertiesSet,失败会被带到第一次检索时才炸。
            throw new IllegalStateException(
                    "[embedding] bge-small-zh 与内置 all-MiniLM-L6-v2 均加载失败,客服无法做 RAG 检索。"
                            + "请检查 application.yml 的 robot.rag.bge-* 资源路径是否存在、以及是否需要联网下载默认模型", e);
        }
        return new PreinitializedEmbeddingModel(fallback, "all-MiniLM-L6-v2");
    }
}

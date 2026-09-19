package com.example.robot.config;

import java.util.List;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.BatchingStrategy;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * 把「已经手动初始化过」的 EmbeddingModel 包一层再交给 Spring,目的只有一个:
 * <b>让容器不再对这个 bean 调第二次 afterPropertiesSet()</b>。
 *
 * <p>为什么需要这层壳:{@code TransformersEmbeddingModel} 实现了
 * {@code InitializingBean},而 {@link EmbeddingModelConfig} 为了做「bge 加载失败自动回退
 * all-MiniLM」必须先自己调一次 {@code afterPropertiesSet()} 探测;但 {@code @Bean} 方法返回的
 * 对象照样会走 Spring 的 {@code initializeBean → invokeInitMethods},于是同一个 ONNX 模型被
 * 加载两遍 —— 每个 OrtSession 自带数十 MB 的 BFC arena,native 内存直接翻倍。
 * 实测(2026-09-10):第二遍加载时 onnxruntime 报
 * {@code BFCArena::AllocateRawInternal Failed to allocate memory for requested buffer of size 43270144},
 * 紧接着 JVM 以 EXCEPTION_ACCESS_VIOLATION 崩在 onnxruntime.dll(堆栈正是
 * {@code TransformersEmbeddingModel.afterPropertiesSet})。本类不实现 InitializingBean,
 * Spring 自然不会二次初始化。</p>
 *
 * <p>除初始化外所有调用都原样转发给被包装的模型,行为与直接用它完全一致。</p>
 */
class PreinitializedEmbeddingModel implements EmbeddingModel {

    private final EmbeddingModel delegate;
    private final String name;

    PreinitializedEmbeddingModel(EmbeddingModel delegate, String name) {
        this.delegate = delegate;
        this.name = name;
    }

    /** 供日志/排查用:当前生效的是哪个模型。 */
    String name() {
        return name;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        return delegate.call(request);
    }

    @Override
    public float[] embed(String text) {
        return delegate.embed(text);
    }

    @Override
    public float[] embed(Document document) {
        return delegate.embed(document);
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        return delegate.embed(texts);
    }

    @Override
    public List<float[]> embed(List<Document> documents, EmbeddingOptions options, BatchingStrategy batchingStrategy) {
        return delegate.embed(documents, options, batchingStrategy);
    }

    @Override
    public EmbeddingResponse embedForResponse(List<String> texts) {
        return delegate.embedForResponse(texts);
    }

    @Override
    public int dimensions() {
        return delegate.dimensions();
    }

    @Override
    public String getEmbeddingContent(Document document) {
        return delegate.getEmbeddingContent(document);
    }
}

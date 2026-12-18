"""LLM 客户端(DeepSeek,走 OpenAI 兼容协议)。

用 LangChain 的 ChatOpenAI 指 DeepSeek 的 base-url,而不是 ChatDeepSeek 专用包:
DeepSeek 的 chat 接口与 OpenAI 完全兼容,少一个包就少一条版本线。

客户端按**配置指纹**缓存:后台设置页把模型/地址/温度改了,指纹一变就重建,
不用重启进程(对应 Java 版的 ChatClientProvider)。
"""

from __future__ import annotations

import logging

from langchain_core.embeddings import Embeddings

from app import config, embedding

log = logging.getLogger(__name__)

_client = None
_client_fp: str | None = None
_plain_client = None
_plain_fp: str | None = None


def _build(api_key: str, base_url: str, model: str, temperature: float):
    from langchain_openai import ChatOpenAI

    return ChatOpenAI(
        model=model,
        api_key=api_key,  # type: ignore[arg-type]
        base_url=base_url,
        temperature=temperature,
        streaming=True,
        # 关掉 langchain 的自动重试叠加:一层就好,别让超时被放大
        max_retries=1,
    )


def client():
    """带工具的会话客户端。工具用 bind_tools 在调用处绑定(见 agent.py)。"""
    global _client, _client_fp
    cfg = config.llm_config()
    fp = config.llm_fingerprint()
    if _client is not None and _client_fp == fp:
        return _client
    _client = _build(cfg.api_key, cfg.base_url, cfg.model, cfg.temperature)
    _client_fp = fp
    log.info("[llm] 已构建 ChatOpenAI:model=%s base_url=%s", cfg.model, cfg.base_url)
    return _client


def plain_client():
    """无工具客户端:用于会话摘要压缩这类纯文本任务。"""
    global _plain_client, _plain_fp
    cfg = config.llm_config()
    fp = config.llm_fingerprint()
    if _plain_client is not None and _plain_fp == fp:
        return _plain_client
    _plain_client = _build(cfg.api_key, cfg.base_url, cfg.model, cfg.temperature)
    _plain_fp = fp
    return _plain_client


def client_for(cfg: config.LlmConfig):
    """按显式配置构建一次性客户端(设置页「测试连接」用,不落缓存)。"""
    return _build(cfg.api_key, cfg.base_url, cfg.model, cfg.temperature)


class OnnxEmbeddings(Embeddings):
    """把本地 ONNX bge-small-zh 适配成 LangChain 的 Embeddings 接口。"""

    def embed_documents(self, texts: list[str]) -> list[list[float]]:
        return embedding.embed(texts)

    def embed_query(self, text: str) -> list[float]:
        return embedding.embed_one(text)

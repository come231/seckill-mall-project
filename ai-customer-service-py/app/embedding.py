"""本地 ONNX embedding(bge-small-zh-v1.5)。

为什么不用 OpenAI / DeepSeek 的 embedding:DeepSeek **没有** /embeddings 接口。
为什么不用 sentence-transformers:那会把 PyTorch 拖进来(Windows 上 ~2.5GB),
而模型 .onnx 早就躺在 Java 版的 resources 里了 —— onnxruntime 直接复用即可,免下载免 torch。

**Pooling 口径必须与 Java 版(Spring AI `TransformersEmbeddingModel`)逐位一致,否则两边
向量落在不同空间,检索会全空**(实测踩过:用 bge 官方文档说的「CLS + 归一化」,与库里
已有向量余弦只有 0.81~0.90,top-k 全部够不到 min-score 阈值 → 永远 0 命中)。

实测口径(2026-10-12,拿 Chroma 里 Java 写进去的向量反推,cos=1.0000):
- **attention_mask 掩码后的 mean pooling**(不是 CLS,也不是「含 padding 的全序列平均」);
- **不做 L2 归一化**(库里向量模长 ≈ 8.8;Chroma 的 cosine 空间自己会归一化,
  所以模长无关紧要 —— 但保持与 Java 同款可以把「谁写的向量」这件事变得无所谓)。
"""

from __future__ import annotations

import logging
import threading
from functools import lru_cache

import numpy as np

from app import config

log = logging.getLogger(__name__)

_MAX_TOKENS = 512
_BATCH = 16

_session = None
_tokenizer = None
_lock = threading.Lock()
_dim: int | None = None


def _ensure_loaded() -> None:
    global _session, _tokenizer, _dim
    if _session is not None:
        return
    with _lock:
        if _session is not None:
            return
        import onnxruntime as ort
        from tokenizers import Tokenizer

        model_path = config.MODEL_DIR / "model.onnx"
        tok_path = config.MODEL_DIR / "tokenizer.json"
        if not model_path.exists() or not tok_path.exists():
            raise RuntimeError(f"未找到 embedding 模型:{model_path}")

        # 只开 CPU;intra_op 线程数交给 onnxruntime 默认
        opts = ort.SessionOptions()
        opts.log_severity_level = 3
        _session = ort.InferenceSession(
            str(model_path), sess_options=opts, providers=["CPUExecutionProvider"]
        )

        tok = Tokenizer.from_file(str(tok_path))
        # 与 Java 版 transformers 分词器同款:补齐 [CLS]/[SEP]、固定长度截断
        tok.enable_truncation(max_length=_MAX_TOKENS)
        _tokenizer = tok

        _dim = int(_session.get_outputs()[0].shape[-1])
        log.info("已加载本地 ONNX embedding:%s(dim=%d)", model_path.name, _dim)


def dimension() -> int:
    _ensure_loaded()
    assert _dim is not None
    return _dim


def embed(texts: list[str]) -> list[list[float]]:
    """批量把文本编码成句向量(掩码 mean pooling,不归一化)。空列表直接返回空。"""
    if not texts:
        return []
    _ensure_loaded()
    assert _session is not None and _tokenizer is not None

    out: list[list[float]] = []
    for i in range(0, len(texts), _BATCH):
        batch = [t if t else " " for t in texts[i : i + _BATCH]]
        encs = _tokenizer.encode_batch(batch)
        max_len = max(len(e.ids) for e in encs)

        ids = np.zeros((len(encs), max_len), dtype=np.int64)
        mask = np.zeros((len(encs), max_len), dtype=np.int64)
        types = np.zeros((len(encs), max_len), dtype=np.int64)
        for r, e in enumerate(encs):
            n = len(e.ids)
            ids[r, :n] = e.ids
            mask[r, :n] = e.attention_mask
            # token_type_ids 全 0:BERT 单句输入不需要句段区分

        hidden = _session.run(
            None, {"input_ids": ids, "attention_mask": mask, "token_type_ids": types}
        )[0]
        # 掩码 mean pooling:分母是真实 token 数,不是 max_len —— 否则同一条文本会被
        # 同批里最长的那条「稀释」,同一句话在不同批次里得到不同向量。
        m = mask.astype(np.float32)[:, :, None]
        summed = (hidden.astype(np.float32) * m).sum(axis=1)
        counts = np.maximum(m.sum(axis=1), 1.0)
        out.extend((summed / counts).astype(np.float32).tolist())
    return out


def embed_one(text: str) -> list[float]:
    return embed([text])[0]


@lru_cache(maxsize=256)
def embed_query_cached(text: str) -> tuple[float, ...]:
    """检索侧的小缓存:同一句话反复问时省一次前向。返回 tuple 以便被 lru_cache 缓存。"""
    return tuple(embed_one(text))


def warmup() -> None:
    """启动时预热,避免第一次提问卡在模型加载上。失败只告警,不拦启动。"""
    try:
        embed_one("预热")
    except Exception:  # noqa: BLE001
        log.warning("embedding 预热失败;RAG 检索将不可用", exc_info=True)

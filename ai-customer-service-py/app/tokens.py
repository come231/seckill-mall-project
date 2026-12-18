"""Token 计数与按 token 边界截断。

优先用 tiktoken 的 cl100k_base(与 Java 版 jtokkit 的 CL100K_BASE 同款编码);
装不上就回落到估算公式——**估算只用于裁剪,不影响正确性**,不值得为它引入硬依赖。

估算口径(与 Java 版 TokenCounter.estimate 一致):
宽字符(CJK/假名/谚文/全角)1 字 1 token,其余 4 字 1 token。
"""

from __future__ import annotations

import logging
import os
import threading

log = logging.getLogger(__name__)

PER_MESSAGE_OVERHEAD = 4

# 预热最多等多久(秒)。0 = 干脆不等,启动即返回。
_WARMUP_TIMEOUT = float(os.environ.get("TIKTOKEN_WARMUP_TIMEOUT", "4"))

_enc = None
_precise = False
_lock = threading.Lock()


def _ensure() -> None:
    """确定计数口径。**取不到锁就直接返回,绝不等待** —— 调用方会走估算。

    非阻塞是有意的:首次 `get_encoding` 要联网下载词典,连不上时实测要 21.5 秒才抛
    ConnectTimeout。若这里用阻塞锁,预热线程下载的这 21 秒里,**每个请求都会陪等**
    (记忆窗口计算要用 token 数),等于把一次网络故障放大成整站卡顿。
    """
    global _enc, _precise
    if _precise:
        return
    if not _lock.acquire(blocking=False):
        return  # 预热线程正在加载:本次按估算,不等
    try:
        if _precise:
            return
        try:
            import tiktoken

            _enc = tiktoken.get_encoding("cl100k_base")
        except Exception:  # noqa: BLE001 —— 拿不到真编码器不是错误
            log.info("tiktoken 不可用,token 计数回落估算公式")
        _precise = True
    finally:
        _lock.release()


def warmup(timeout: float | None = None) -> None:
    """启动时把「有没有 tiktoken」确定下来,但**有上限**,别拖住启动。

    首次 `get_encoding` 会去下载 cl100k_base 的 BPE 文件(已缓存时是毫秒级)。代价落在
    第一个请求里就是「首字莫名慢几秒」,落在 `/robot/health` 里就是探活被拖超时
    —— 实测 2026-10-12:该文件所在主机不可达时整整卡 21.5 秒。

    所以:后台线程去加载,主线程最多等 `timeout` 秒。到点没结果就先按估算公式跑
    (估值只用于裁剪,不影响正确性);后台那份仍在继续,真下下来了后续调用会自动用上。
    """
    if timeout is None:
        timeout = _WARMUP_TIMEOUT
    t = threading.Thread(target=_ensure, name="token-warmup", daemon=True)
    t.start()
    t.join(timeout)
    if t.is_alive():
        log.info("tiktoken 编码器 %.0fs 内未就绪,先按估算公式计数(后台仍在尝试)", timeout)
    elif _enc is not None:
        log.info("tiktoken 编码器已就绪(token 计数为精确值)")


def _is_wide(ch: str) -> bool:
    cp = ord(ch)
    return (
        0x1100 <= cp <= 0x115F  # 谚文字母
        or 0x2E80 <= cp <= 0xA4CF  # CJK 部首~彝文
        or 0xAC00 <= cp <= 0xD7A3  # 谚文音节
        or 0xF900 <= cp <= 0xFAFF  # CJK 兼容表意
        or 0xFE30 <= cp <= 0xFE4F  # CJK 兼容形式
        or 0xFF00 <= cp <= 0xFF60  # 全角
        or 0xFFE0 <= cp <= 0xFFE6
        or 0x20000 <= cp <= 0x3FFFD  # 扩展 CJK
    )


def _estimate(text: str) -> int:
    wide = sum(1 for c in text if _is_wide(c))
    narrow = len(text) - wide
    return wide + (narrow + 3) // 4


def count(text: str | None) -> int:
    if not text:
        return 0
    _ensure()
    if _enc is not None:
        try:
            return len(_enc.encode(text))
        except Exception:  # noqa: BLE001
            pass
    return _estimate(text)


def tail(text: str | None, max_tokens: int) -> str:
    """从**尾部**保留最多 max_tokens 个 token(按 token 边界切,不切碎汉字)。"""
    if not text:
        return ""
    if max_tokens <= 0:
        return ""
    _ensure()
    if _enc is not None:
        try:
            ids = _enc.encode(text)
            if len(ids) <= max_tokens:
                return text
            return _enc.decode(ids[-max_tokens:])
        except Exception:  # noqa: BLE001
            pass
    # 估算兜底:粗按字符切,保证不超上限
    return text[-max_tokens:]


def precise() -> bool:
    _ensure()
    return _enc is not None

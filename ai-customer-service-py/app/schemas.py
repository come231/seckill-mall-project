"""统一响应体与请求模型。

响应体契约 `{code, msg, data}` 与 Java 版 `common/Result` 一致:`code=200` 成功、
`msg="success"`、失败时 `data=null`。

⚠ **管理端鉴权失败返回 HTTP 200 + body `code=401/403`**,不是 HTTP 401/403 ——
前端的 `robotReq` 拦截器只看 `res.code`,改动会让管理页整片失效。
只有 `ChatGuardFilter` 那一层的拒绝(体积/校验/限流)才用真 4xx。
"""

from __future__ import annotations

from typing import Any

from pydantic import BaseModel, ConfigDict


# ---------------------------------------------------------------- 响应

def ok(data: Any = None) -> dict:
    return {"code": 200, "msg": "success", "data": data}


def error(msg: str, code: int = 500) -> dict:
    return {"code": code, "msg": msg, "data": None}


# ---------------------------------------------------------------- 请求

class ChatReq(BaseModel):
    """对话请求。token 是可选的商城 access token(与 Authorization 头等价,头优先)。"""

    model_config = ConfigDict(extra="ignore")

    message: str | None = None
    sessionId: str | None = None
    token: str | None = None


class TransferReq(BaseModel):
    model_config = ConfigDict(extra="ignore")

    sessionId: str | None = None
    reason: str | None = None


class ManualReq(BaseModel):
    model_config = ConfigDict(extra="ignore")

    title: str | None = None
    content: str | None = None


class GenReq(BaseModel):
    model_config = ConfigDict(extra="ignore")

    expireHours: int | None = None
    remark: str | None = None


class SettingsReq(BaseModel):
    """后台表单提交体。字段为 None 或空串表示「该项恢复默认」。

    ⚠ `anonKeyBySession` 是布尔开关,页面上存的是 ip/session 两个字符串。
    None 必须保持 None —— 那是「恢复默认」的语义,不能悄悄写成 False。
    """

    model_config = ConfigDict(extra="ignore")

    baseUrl: str | None = None
    apiKey: str | None = None
    model: str | None = None
    temperature: float | None = None
    ragTopK: int | None = None
    ragMinScore: float | None = None
    ragShowSource: bool | None = None
    memoryTokenBudget: int | None = None
    memorySummaryTokens: int | None = None
    memorySummaryEnabled: bool | None = None
    rateLimitEnabled: bool | None = None
    rateLimitPerMinute: int | None = None
    rateLimitWindowSeconds: int | None = None
    anonKeyBySession: bool | None = None
    maxMessageChars: int | None = None
    promptInjectionGuard: bool | None = None

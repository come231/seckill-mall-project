"""两口子应用级中间件:安全响应头 + 问答接口守卫。

**为什么写成纯 ASGI 中间件而不是 `BaseHTTPMiddleware`**:守卫必须在**业务之前**读到请求体
(限流、校验都要看 message),读完之后还要把 body 原样交给下游 FastAPI —— 而 Starlette 的
`BaseHTTPMiddleware` 对「读完 body 再传给下游」这件事各版本行为不一致(有的能重放、
有的下游只收到空 body)。纯 ASGI 里自己管 `receive`,一份代码行为完全确定:

    receive 收全 body → 校验 → 换成一个"只吐这一次"的 receive 交给下游

**顺序有语义**(对应 Java 版的 SecurityHeadersFilter → ChatGuardFilter):
1. 体积上限:先看 Content-Length(便宜,不用读 body),再按读取字节数兜住 chunked 编码;
2. 入参校验:sessionId 格式 → message 非空与长度(长度判在**归一化之后**,
   否则一串零宽字符就能把长度撑爆);
3. 限流:必须在调用模型之前,否则拦不住成本。
"""

from __future__ import annotations

import json
import logging
import time

from app import config, schemas, security

log = logging.getLogger(__name__)

GUARDED_PATHS = frozenset({"/robot/chat", "/robot/chat/stream"})

_SECURITY_HEADERS = (
    # 禁止浏览器把响应"猜"成别的类型 —— XSS 的一大类就是把 JSON 当 HTML 解析出来
    (b"x-content-type-options", b"nosniff"),
    (b"x-frame-options", b"DENY"),
    # 本服务不返回任何 HTML(只有 JSON 与 SSE),所以这份"全禁" CSP 是零成本的
    (b"content-security-policy",
     b"default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"),
    # 不要把 URL(可能含 sessionId)通过 Referer 泄露给第三方站点
    (b"referrer-policy", b"no-referrer"),
)


class SecurityHeadersMiddleware:
    """给**所有**响应加安全头,包括守卫产生的 400/413/429 —— 否则会出现
    「正常响应有防护头、被拒绝的响应没有」这种半截状态,排查时非常费解。"""

    def __init__(self, app) -> None:
        self.app = app

    async def __call__(self, scope, receive, send) -> None:
        if scope.get("type") != "http":
            return await self.app(scope, receive, send)

        async def send_with_headers(message):
            if message["type"] == "http.response.start":
                headers = list(message.get("headers") or [])
                present = {k.lower() for k, _ in headers}
                headers.extend((k, v) for k, v in _SECURITY_HEADERS if k not in present)
                message = {**message, "headers": headers}
            await send(message)

        await self.app(scope, receive, send_with_headers)


class ChatGuardMiddleware:
    """问答接口的守卫:体积 → 校验 → 限流,三道关都在进业务之前。"""

    def __init__(self, app) -> None:
        self.app = app

    async def __call__(self, scope, receive, send) -> None:
        if (scope.get("type") != "http"
                or scope.get("method", "").upper() != "POST"
                or scope.get("path") not in GUARDED_PATHS):
            return await self.app(scope, receive, send)

        max_body = config.MAX_BODY_BYTES
        headers = {
            k.decode("latin-1").lower(): v.decode("latin-1")
            for k, v in (scope.get("headers") or [])
        }

        # ---- 第 1 关:体积。先看声明的 Content-Length(便宜,不用读 body)----
        declared = headers.get("content-length")
        if declared and declared.isdigit() and int(declared) > max_body:
            return await _reject(send, 413, f"请求体过大(上限 {max_body} 字节)。")

        # ---- 第 2 关:读 body(chunked 编码没有 Content-Length,只能靠这里兜)----
        body = bytearray()
        while True:
            message = await receive()
            if message["type"] == "http.disconnect":
                return
            body += message.get("body", b"")
            if len(body) > max_body:
                return await _reject(send, 413, f"请求体过大(上限 {max_body} 字节)。")
            if not message.get("more_body"):
                break
        raw = bytes(body)

        # ---- 第 3 关:入参校验 ----
        try:
            payload = json.loads(raw) if raw.strip() else None
        except (ValueError, UnicodeDecodeError):
            return await _reject(send, 400, "请求体不是合法 JSON。")
        if not isinstance(payload, dict):
            payload = {}

        message = _text_of(payload, "message")
        session_id = _text_of(payload, "sessionId")

        try:
            security.check_session_id(session_id)
            # 长度判在归一化之后:否则一串零宽字符就能把长度撑爆(归一化会把它们剔掉)
            security.check_message(security.normalize(message), config.max_message_chars())
        except security.ValidationError as e:
            return await _reject(send, 400, str(e))

        # ---- 第 4 关:限流 ----
        if config.rate_limit_enabled():
            # 身份只认 Authorization 头,**不认请求体里的 token**:读 body 拿 token 意味着
            # 每个请求都要为限流多解析一遍 JSON,而且 body 里的身份在验签之前毫无意义。
            user_id = security.verify_mall_token(headers.get("authorization"))
            key, kind = security.rate_limit_identity(user_id, session_id, scope, headers)
            decision = _acquire(key)
            if decision is not None and not decision.allowed:
                if _log_budget():
                    # 只记限流键与等待时长,不记 message 内容
                    log.warning("[ratelimit] 拒绝 %s 维度 key=%s ,%d 秒后可再试",
                                kind, key, decision.retry_after_seconds)
                return await _reject(
                    send, 429,
                    f"提问太频繁了,请 {decision.retry_after_seconds} 秒后再试。",
                    decision,
                )

        # 校验与限流都过了,交给业务;body 通过一个"只吐一次"的 receive 重放
        sent = False

        async def replay():
            nonlocal sent
            if sent:
                # 下游正常只会读一次;真读第二次时按"没有更多"回应,而不是重放同一份 body
                return {"type": "http.request", "body": b"", "more_body": False}
            sent = True
            return {"type": "http.request", "body": raw, "more_body": False}

        await self.app(scope, replay, send)


# ---------------------------------------------------------------- 辅助

def _text_of(payload: dict, field: str):
    """对齐 Jackson 的 `JsonNode.asText()`:null → None,其余转成文本。"""
    if field not in payload:
        return None
    v = payload[field]
    if v is None:
        return None
    if isinstance(v, bool):
        return "true" if v else "false"
    if isinstance(v, str):
        return v
    if isinstance(v, (int, float)):
        return str(v)
    if isinstance(v, (dict, list)):
        return ""  # Jackson 对非值节点 asText() 返回空串
    return str(v)


_rate_log_used = 0
_rate_log_window = 0.0
RATE_LOG_PER_MINUTE = 20


def _log_budget() -> bool:
    """限流 WARN 的日志配额:每分钟最多 20 条。

    限流拒绝是「攻击者能按自己意愿触发」的日志 —— 一个脚本刷 10 万次就写 10 万行 WARN,
    日志本身成了攻击面。被丢掉的只是日志行,行为不受影响。
    """
    global _rate_log_used, _rate_log_window
    now = time.monotonic()
    if now - _rate_log_window >= 60.0:
        _rate_log_window = now
        _rate_log_used = 0
    _rate_log_used += 1
    return _rate_log_used <= RATE_LOG_PER_MINUTE


def _acquire(key: str):
    """取一次限流判定。限流器**彻底坏掉**时返回 None = 放行。

    正常情况 Redis 出问题由 ResilientRateLimiter 兜住并降级到内存实现;走到这里的异常
    说明连内存实现都抛了。此时只剩两个选择:让每个请求 500,或者放行但不限流。
    选后者 —— 限流是为了省钱省资源,它彻底坏掉不该把客服整个打挂。但绝不静默:
    打 WARN(受配额约束),让「限流实际上没在生效」看得见。
    """
    try:
        return security.limiter().acquire(key)
    except Exception as e:  # noqa: BLE001
        if _log_budget():
            log.warning("[ratelimit] 限流器异常,本次请求放行(限流暂未生效): %s", e)
        return None


async def _reject(send, status: int, msg: str, decision=None) -> None:
    """统一拒绝响应:HTTP 状态码 + 统一 Result JSON;有限流判定时补标准限流头。

    拒绝发生在**进入流式状态之前**,此时返回 4xx JSON 比塞一个 SSE `done` 事件更准确 ——
    后者是「模型流式过程中出错」的通道,拿它传「你没通过校验」会让前端无法区分
    「该重试」和「该改内容」。
    """
    headers = [(b"content-type", b"application/json; charset=utf-8")]
    if decision is not None:
        reset_at = int(time.time()) + decision.retry_after_seconds
        headers += [
            (b"retry-after", str(decision.retry_after_seconds).encode()),
            (b"x-ratelimit-limit", str(decision.limit).encode()),
            (b"x-ratelimit-remaining", str(decision.remaining).encode()),
            (b"x-ratelimit-reset", str(reset_at).encode()),
        ]
    body = json.dumps(schemas.error(msg, status), ensure_ascii=False).encode("utf-8")
    headers.append((b"content-length", str(len(body)).encode()))

    await send({"type": "http.response.start", "status": status, "headers": headers})
    await send({"type": "http.response.body", "body": body, "more_body": False})

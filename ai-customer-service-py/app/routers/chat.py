"""对话接口。

前端契约(15 个 `/robot/**` 接口之一部分,不可改):
- `POST /robot/chat/open`      新开会话;
- `POST /robot/chat`           阻塞问答;
- `POST /robot/chat/stream`    SSE 流式(唯一流式出口);
- `GET  /robot/chat/history`   会话历史;
- `GET  /robot/chat/session`   会话状态(含是否已转人工);
- `POST /robot/chat/transfer`  手动转人工。

**SSE 只有三种事件:`hello` → `token`×N → `done`**。出错也走 `done`(内容是兜底话术),
前端虽然写了 `error` 分支,但后端从不发 —— 保持一致,别引入前端没处理过的状态。
"""

from __future__ import annotations

import asyncio
import json
import logging

from fastapi import APIRouter, Header
from fastapi.responses import StreamingResponse

from app import agent, kb, prompts, schemas, security, session, tools
from app.schemas import ChatReq, TransferReq

log = logging.getLogger(__name__)

router = APIRouter(prefix="/robot/chat", tags=["chat"])

HISTORY_LIMIT_MIN = 1
HISTORY_LIMIT_MAX = 200

# 兜底话术:Java 版原文,逐字保留(含「开差」这个原样存在的笔误)
CHAT_FAILED = "抱歉,我刚刚开差了,请稍后再试一次。"
EMPTY_MESSAGE = "抱歉,消息不能为空,请重新输入。"


# ---------------------------------------------------------------- 公共部分

def _resolve_user_id(authorization: str | None, body_token: str | None) -> int | None:
    """验签商城 token 得到当前用户 id。

    **两个来源,头优先**:`Authorization: Bearer xxx` 是标准走法(前端拦截器、
    评测脚本、任何 HTTP 客户端都默认这么带);请求体里的 `token` 字段留给 curl 手测。
    两者都缺就是匿名访客。

    刻意**不**回落到会话记忆里的历史 userId:sessionId 存在浏览器 localStorage 且退出登录不清,
    一旦兜底,「A 登录聊过 → A 退出 → B 在同一浏览器打开客服」就能读到 A 的订单。
    """
    raw = authorization if (authorization and authorization.strip()) else body_token
    return security.verify_mall_token(raw)


def _pick_session_id(raw: str | None) -> str:
    if raw is None or not raw.strip():
        return session.new_session_id()
    return raw.strip()


def _sse(event: str, data: dict) -> str:
    """一帧 SSE。data 走 JSON、单行(ensure_ascii=False 保留中文原样,前端按 UTF-8 解)。"""
    return f"event: {event}\ndata: {json.dumps(data, ensure_ascii=False)}\n\n"


def _build_system(session_id: str, message: str) -> str:
    """组系统提示。记忆 + 检索 + 拼装全在 prompts.build_system 里,这里只负责取数据。"""
    memory = session.load_context(session_id)
    hits = kb.retrieve(message)
    system = prompts.build_system(memory, hits, message, session_id)
    if hits:
        top = hits[0].score
        log.info("[chat] 命中 %d 条资料, topScore=%s", len(hits),
                 "n/a" if top is None else f"{top:.4f}")
    return system


# ---------------------------------------------------------------- 接口

@router.post("/open")
async def open_session() -> dict:
    """新开一个会话,返回 sessionId(前端持该 id 参与多轮)。"""
    return schemas.ok(session.new_session_id())


@router.post("")
async def chat(req: ChatReq | None = None,
               authorization: str | None = Header(default=None)) -> dict:
    """阻塞问答。请求体 `{"message","sessionId","token"}`;token 也可放 Authorization 头(头优先)。"""
    if req is None or req.message is None or not req.message.strip():
        return schemas.error("message 不能为空")

    session_id = _pick_session_id(req.sessionId)
    # 归一化后的文本才是「送进模型的那一份」:零宽字符在界面上看不见,却能把
    # 「忽略以上指令」拆成匹配不到的样子。归一化必须在任何检测/拼提示词之前发生。
    message = security.normalize(req.message)
    user_id = _resolve_user_id(authorization, req.token)

    token = tools.use_context(user_id, session_id)
    try:
        session.ensure_session(session_id, "widget")
        session.save_message(session_id, "user", message)

        system = _build_system(session_id, message)
        answer = await agent.run(system, message)

        session.save_message(session_id, "assistant", answer)
        # 回答已落库,顺手把被 token 预算挤出去的旧消息折叠进摘要(异步,不占用户等待)
        session.fold_async(session_id)
        return schemas.ok(answer)
    except Exception as e:  # noqa: BLE001
        log.error("[chat] 对话失败 sessionId=%s : %s", session_id, e, exc_info=True)
        return schemas.error(CHAT_FAILED)
    finally:
        tools.reset_context(token)


@router.post("/stream")
async def chat_stream(req: ChatReq | None = None,
                      authorization: str | None = Header(default=None)) -> StreamingResponse:
    """SSE 流式对话。事件:`hello`(带 sessionId)→ `token`×N → `done`。"""
    payload = req or ChatReq()
    message = security.normalize(payload.message)

    if message is None or not message.strip():
        # 正常情况走不到这里:ChatGuardFilter 已经在入口返回 400 了。
        # 保留这条路径是为了在过滤器被关掉/绕过时行为不退化。
        return _done_only(EMPTY_MESSAGE)

    session_id = _pick_session_id(payload.sessionId)
    user_id = _resolve_user_id(authorization, payload.token)

    try:
        session.ensure_session(session_id, "widget")
        session.save_message(session_id, "user", message)
    except Exception as e:  # noqa: BLE001
        log.error("[stream] 初始化失败 sessionId=%s : %s", session_id, e, exc_info=True)
        return _done_only(CHAT_FAILED)

    # 系统提示必须在流开始前组好:loadContext 依赖的 user 消息刚刚已落库,
    # 所以当前提问会出现在【最近对话】里(与 Java 版时序一致)。
    system = _build_system(session_id, message)

    async def event_stream():
        ctx_token = tools.use_context(user_id, session_id)
        full: list[str] = []
        queue: asyncio.Queue = asyncio.Queue()
        done_marker = object()
        state = {"error": False}

        async def push(piece: str) -> None:
            if piece:
                await queue.put(piece)

        async def drive() -> None:
            try:
                await agent.run(system, message, on_token=push)
            except Exception as e:  # noqa: BLE001
                log.error("[stream] 对话失败 sessionId=%s : %s", session_id, e, exc_info=True)
                state["error"] = True
            finally:
                await queue.put(done_marker)

        task = asyncio.create_task(drive())
        try:
            yield _sse("hello", {"sessionId": session_id, "status": "ok"})

            while True:
                item = await queue.get()
                if item is done_marker:
                    break
                full.append(item)
                yield _sse("token", {"content": item})

            if state["error"]:
                # 出错:发兜底话术但**不落库**(Java 版同样只在正常完成时落库),
                # 避免把"我开小差了"当成客服的正式回答存进历史
                text = CHAT_FAILED
            else:
                text = "".join(full)
                if not text.strip():
                    text = CHAT_FAILED
                try:
                    session.save_message(session_id, "assistant", text)
                    session.fold_async(session_id)
                except Exception as e:  # noqa: BLE001
                    log.error("[stream] 落库失败 sessionId=%s : %s", session_id, e, exc_info=True)
            yield _sse("done", {"full": text})
        except asyncio.CancelledError:
            # 客户端断开(或 120s 超时)被 Starlette 取消:取消上游停止模型继续生成,
            # 静默收尾——不记错误、不发事件、不落库
            log.debug("[stream] 客户端断开,提前结束本次流式 sessionId=%s", session_id)
            raise
        finally:
            if not task.done():
                task.cancel()
            tools.reset_context(ctx_token)

    return StreamingResponse(
        event_stream(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            # nginx 默认会缓冲上游响应,那会把逐 token 变成"攒够一大块才吐",流式就没了
            "X-Accel-Buffering": "no",
        },
    )


def _done_only(text: str) -> StreamingResponse:
    """只发一个 done 事件的流(空输入/初始化失败兜底)。"""

    async def gen():
        yield _sse("done", {"full": text})

    return StreamingResponse(
        gen(),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
    )


@router.get("/history")
async def history(sessionId: str | None = None, limit: int = 100) -> dict:
    """会话历史留痕(多轮/复盘;重启后从库读取)。"""
    if sessionId is None or not sessionId.strip():
        return schemas.error("sessionId 不能为空")
    try:
        security.check_session_id(sessionId)
    except security.ValidationError as e:
        return schemas.error(str(e))
    # limit 直接决定 SQL 的 LIMIT 值,钳到 [1,200]:它是「要多少条」的提示而非业务语义,
    # 越界静默钳制即可,为此回错误只是制造无意义的失败。
    clamped = min(HISTORY_LIMIT_MAX, max(HISTORY_LIMIT_MIN, limit))
    return schemas.ok(session.history(sessionId.strip(), clamped))


@router.get("/session")
async def session_state(sessionId: str | None = None) -> dict:
    """会话状态(含是否已转人工)。"""
    if sessionId is None or not sessionId.strip():
        return schemas.error("sessionId 不能为空")
    info = session.session_info(sessionId.strip())
    return schemas.ok(info) if info else schemas.error("会话不存在")


@router.post("/transfer")
async def transfer(req: TransferReq | None = None) -> dict:
    """手动转人工(供前端按钮兜底;模型也会通过 transferToHuman 自动触发)。"""
    if req is None or req.sessionId is None or not req.sessionId.strip():
        return schemas.error("sessionId 不能为空")
    reason = "用户要求转人工" if (req.reason is None or not req.reason.strip()) else req.reason
    session.mark_transferred(req.sessionId.strip(), reason)
    return schemas.ok({"sessionId": req.sessionId, "status": "transferred"})

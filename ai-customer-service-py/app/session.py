"""会话多轮记忆:token 预算窗口 + 滚动摘要 + 业务记忆(memory_json)。

移植自 Java 版 SessionService / SummaryService。核心规则:

1. 从**最新一条**往前累加,直到 token 预算用尽为止,多出来的旧消息被挤出窗口;
2. 被挤出的旧消息异步压缩进 `ai_session.summary`(滚动摘要),用 `summary_upto_id`
   划出「原文窗口」的起点(<= 该 id 的消息已并入摘要,不再作为原文注入);
3. `updateSummary` 带 `summary_upto_id < ?` 的前进守卫,保证摘要只进不退。

时间口径:MySQL 连接串已固定 `SET time_zone='+08:00'`,所以库里 NOW() 与我们一致。
"""

from __future__ import annotations

import json
import logging
import threading
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field

from app import config, db, prompts, tokens

log = logging.getLogger(__name__)

# 安全阀而非裁剪策略:正常情况下 token 预算先到,200 条只是个上限
MAX_WINDOW_MESSAGES = 200

# 折叠摘要的触发条件:被挤出 ≥4 条,或合计 ≥500 token —— 太少就再等等,
# 免得每轮都调一次 LLM 去做几乎无意义的压缩。
MIN_FOLD_MESSAGES = 4
BIG_MESSAGE_TOKENS = 500
MAX_FOLD_MESSAGES = 60

_fold_pool = ThreadPoolExecutor(max_workers=2, thread_name_prefix="session-summary")
_in_flight: set[str] = set()
_in_flight_lock = threading.Lock()


# ---------------------------------------------------------------- 数据类

@dataclass(frozen=True)
class Msg:
    id: int
    role: str
    content: str


@dataclass
class Context:
    summary: str = ""
    messages: list[Msg] = field(default_factory=list)
    memory: dict[str, str] = field(default_factory=dict)
    summary_tokens: int = 0
    message_tokens: int = 0
    used_tokens: int = 0
    budget: int = 0
    dropped: int = 0
    window_from_id: int = 0
    newest_id: int = 0

    def has_summary(self) -> bool:
        return bool(self.summary and self.summary.strip())

    def is_empty(self) -> bool:
        return not self.has_summary() and not self.messages and not self.memory


# ---------------------------------------------------------------- 建表迁移

def migrate() -> None:
    """幂等补列(老库升级用)。失败只告警:记忆退化为「只有最近对话」。"""
    stmts = [
        "ALTER TABLE ai_session ADD COLUMN summary TEXT COMMENT '较早对话的滚动摘要'",
        "ALTER TABLE ai_session ADD COLUMN summary_upto_id BIGINT NOT NULL DEFAULT 0 COMMENT '摘要已覆盖到的消息 id'",
        "ALTER TABLE ai_session ADD COLUMN summary_time DATETIME DEFAULT NULL COMMENT '摘要最近更新时间'",
        "ALTER TABLE ai_message ADD INDEX idx_session_msg (session_id, id)",
    ]
    checks = [
        ("ai_session", "summary"),
        ("ai_session", "summary_upto_id"),
        ("ai_session", "summary_time"),
        ("ai_message", "idx_session_msg"),
    ]
    for (table, name), ddl in zip(checks, stmts):
        try:
            row = db.query_one(
                "SELECT COUNT(*) AS n FROM information_schema.COLUMNS "
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = %s AND COLUMN_NAME = %s",
                (table, name),
            )
            if row and int(row["n"]) > 0:
                continue
            row = db.query_one(
                "SELECT COUNT(*) AS n FROM information_schema.STATISTICS "
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = %s AND INDEX_NAME = %s",
                (table, name),
            )
            if row and int(row["n"]) > 0:
                continue
            db.execute(ddl)
            log.info("[session] 已补迁移:%s.%s", table, name)
        except Exception:  # noqa: BLE001
            log.warning("[session] 迁移 %s.%s 失败(记忆降级为仅近期对话)", table, name, exc_info=True)


# ---------------------------------------------------------------- 基本读写

def new_session_id() -> str:
    import random
    import time

    return f"S{int(time.time() * 1000)}-{random.randint(1000, 9999)}"


def ensure_session(session_id: str, source: str = "widget") -> None:
    db.execute(
        "INSERT INTO ai_session (session_id, source, status) VALUES (%s, %s, 'active') "
        "ON DUPLICATE KEY UPDATE session_id = session_id",
        (session_id, source),
    )


def save_message(session_id: str, role: str, content: str, extra: str | None = None) -> None:
    db.execute(
        "INSERT INTO ai_message (session_id, role, content, extra) VALUES (%s, %s, %s, %s)",
        (session_id, role, content, extra),
    )


def memory(session_id: str) -> dict[str, str]:
    row = db.query_one("SELECT memory_json FROM ai_session WHERE session_id = %s", (session_id,))
    if not row or not row.get("memory_json"):
        return {}
    try:
        data = json.loads(row["memory_json"])
        return {str(k): str(v) for k, v in data.items()} if isinstance(data, dict) else {}
    except (ValueError, TypeError):
        return {}


def remember(session_id: str, key: str, value: str | None) -> None:
    """把工具命中的业务事实记进会话记忆,供后续轮次指代复用。失败只告警。"""
    if value is None or str(value).strip() == "":
        return
    try:
        merged = memory(session_id)
        merged[key] = str(value)
        payload = json.dumps(merged, ensure_ascii=False)
        # 超过列宽就丢弃(而不是截断成半个 JSON —— 那会让整段记忆读不出来)
        if len(payload) > 1000:
            return
        ensure_session(session_id)
        db.execute(
            "UPDATE ai_session SET memory_json = %s WHERE session_id = %s", (payload, session_id)
        )
    except Exception:  # noqa: BLE001
        log.warning("[session] 写入 memory_json 失败 sessionId=%s", session_id, exc_info=True)


# ---------------------------------------------------------------- 记忆窗口

def load_context(session_id: str) -> Context:
    budget = max(0, config.memory_token_budget())
    try:
        row = db.query_one(
            "SELECT summary, summary_upto_id, memory_json FROM ai_session WHERE session_id = %s",
            (session_id,),
        )
        summary_raw = (row or {}).get("summary") or ""
        upto_id = int((row or {}).get("summary_upto_id") or 0)
        mem = memory(session_id)

        # 摘要本身也要受 token 上限约束(超过就从**头部**裁,保住最新的信息)
        summary_cap = min(max(0, config.memory_summary_tokens()), budget)
        summary = tokens.tail(summary_raw, summary_cap)
        summary_tokens = tokens.count(summary)

        rows = db.query_all(
            "SELECT id, role, content FROM ai_message "
            "WHERE session_id = %s AND id > %s ORDER BY id DESC LIMIT %s",
            (session_id, upto_id, MAX_WINDOW_MESSAGES),
        )

        remaining = budget - summary_tokens
        kept: list[Msg] = []
        msg_tokens = 0
        for r in rows:
            content = r.get("content") or ""
            cost = tokens.count(content) + tokens.PER_MESSAGE_OVERHEAD
            if msg_tokens + cost > remaining:
                break  # 预算到顶:更旧的一律丢弃(它们会被折叠进摘要)
            kept.append(Msg(int(r["id"]), str(r["role"]), content))
            msg_tokens += cost

        kept.reverse()  # 反转为时间正序
        newest_id = kept[-1].id if kept else 0
        window_from = kept[0].id if kept else 0
        return Context(
            summary=summary,
            messages=kept,
            memory=mem,
            summary_tokens=summary_tokens,
            message_tokens=msg_tokens,
            used_tokens=summary_tokens + msg_tokens,
            budget=budget,
            dropped=max(0, len(rows) - len(kept)),
            window_from_id=window_from,
            newest_id=newest_id,
        )
    except Exception:  # noqa: BLE001 —— DB/配置异常降级为空上下文,不打断对话
        log.warning("[session] loadContext 失败 sessionId=%s", session_id, exc_info=True)
        return Context(budget=budget)


def summary_state(session_id: str) -> tuple[str, int]:
    row = db.query_one(
        "SELECT summary, summary_upto_id FROM ai_session WHERE session_id = %s", (session_id,)
    )
    return ((row or {}).get("summary") or "", int((row or {}).get("summary_upto_id") or 0))


def update_summary(session_id: str, summary: str, upto_id: int) -> int:
    """前进守卫:只有新的 upto_id 更大时才写入,摘要不会倒退。返回影响行数。"""
    return db.execute(
        "UPDATE ai_session SET summary = %s, summary_upto_id = %s, summary_time = NOW() "
        "WHERE session_id = %s AND summary_upto_id < %s",
        (summary, upto_id, session_id, upto_id),
    )


def messages_between(session_id: str, after_id: int, before_id: int, limit: int) -> list[Msg]:
    rows = db.query_all(
        "SELECT id, role, content FROM ai_message "
        "WHERE session_id = %s AND id > %s AND id < %s ORDER BY id LIMIT %s",
        (session_id, after_id, before_id, limit),
    )
    return [Msg(int(r["id"]), str(r["role"]), r.get("content") or "") for r in rows]


# ---------------------------------------------------------------- 转人工 / 信息 / 历史

def mark_transferred(session_id: str, reason: str | None) -> None:
    ensure_session(session_id)
    db.execute(
        "UPDATE ai_session SET status = 'transferred', transfer_reason = %s "
        "WHERE session_id = %s AND status <> 'transferred'",
        (reason or "用户要求转人工", session_id),
    )


def session_info(session_id: str) -> dict | None:
    row = db.query_one(
        "SELECT session_id, source, status, transfer_reason, summary_time, summary_upto_id, summary "
        "FROM ai_session WHERE session_id = %s",
        (session_id,),
    )
    if not row:
        return None
    cnt = db.query_one(
        "SELECT COUNT(*) AS n FROM ai_message WHERE session_id = %s", (session_id,)
    )
    summary = row.get("summary") or ""
    st = row.get("summary_time")
    return {
        "sessionId": row["session_id"],
        "source": row.get("source"),
        "status": row.get("status"),
        "transferReason": row.get("transfer_reason"),
        "summaryTime": st.strftime("%Y-%m-%d %H:%M:%S") if st else None,
        "summaryUptoId": int(row.get("summary_upto_id") or 0),
        "summaryChars": len(summary),
        "messageCount": int((cnt or {}).get("n") or 0),
    }


def history(session_id: str, limit: int = 100) -> list[dict]:
    if limit and limit > 0:
        rows = db.query_all(
            "SELECT id, role, content, create_time FROM ai_message "
            "WHERE session_id = %s ORDER BY id LIMIT %s",
            (session_id, limit),
        )
    else:
        rows = db.query_all(
            "SELECT id, role, content, create_time FROM ai_message WHERE session_id = %s ORDER BY id",
            (session_id,),
        )
    out = []
    for r in rows:
        ct = r.get("create_time")
        out.append(
            {
                "id": int(r["id"]),
                "role": r.get("role"),
                "content": r.get("content"),
                "createTime": ct.strftime("%Y-%m-%d %H:%M:%S") if ct else None,
            }
        )
    return out


# ---------------------------------------------------------------- 摘要折叠

def fold_async(session_id: str) -> None:
    """把挤出窗口的旧消息折进摘要。异步且按会话串行,绝不阻塞对话。"""
    if not session_id or not config.memory_summary_enabled():
        return
    with _in_flight_lock:
        if session_id in _in_flight:
            return
        _in_flight.add(session_id)
    _fold_pool.submit(_fold_guarded, session_id)


def _fold_guarded(session_id: str) -> None:
    try:
        _fold(session_id)
    except Exception:  # noqa: BLE001
        log.warning("[summary] 折叠失败 sessionId=%s", session_id, exc_info=True)
    finally:
        with _in_flight_lock:
            _in_flight.discard(session_id)


def _fold(session_id: str) -> bool:
    state_summary, state_upto = summary_state(session_id)
    ctx = load_context(session_id)
    if ctx.window_from_id <= 0 or ctx.newest_id <= 0:
        return False  # 没有任何内容被挤出窗口

    cutoff = ctx.window_from_id
    evicted = messages_between(session_id, state_upto, cutoff, MAX_FOLD_MESSAGES)
    if not evicted:
        return False

    fold_tokens = sum(tokens.count(m.content) + tokens.PER_MESSAGE_OVERHEAD for m in evicted)
    if len(evicted) < MIN_FOLD_MESSAGES and fold_tokens < BIG_MESSAGE_TOKENS:
        return False  # 攒够再压,避免每轮都调一次 LLM

    sys_prompt = prompts.summary_prompt()
    if not sys_prompt:
        return False

    merged = _merge(sys_prompt, state_summary, evicted)
    if not merged:
        return False

    limit = max(1, config.memory_summary_tokens())
    capped = tokens.tail(merged.strip(), limit)
    new_upto = evicted[-1].id
    written = update_summary(session_id, capped, new_upto) > 0
    if written:
        log.info("[summary] 已折叠 %d 条旧消息 sessionId=%s upto=%d", len(evicted), session_id, new_upto)
    return written


def _merge(system_prompt: str, existing: str, evicted: list[Msg]) -> str | None:
    from app.llm import plain_client

    user = "【已有摘要】(无,这是第一次压缩)\n\n" if not existing.strip() else f"【已有摘要】\n{existing}\n\n"
    user += "【新增对话】\n"
    for m in evicted:
        who = "用户" if m.role == "user" else "客服"
        user += f"{who}: {m.content.replace(chr(10), ' ')}\n"
    limit = max(1, config.memory_summary_tokens())
    user += (
        f"\n\n请输出合并后的摘要正文,不超过 {limit} 个 token(约 {limit} 个汉字)。"
        "只输出摘要,不要任何标题或解释。"
    )
    try:
        resp = plain_client().invoke(
            [("system", system_prompt), ("user", user)]
        )
        text = resp.content if isinstance(resp.content, str) else str(resp.content)
        return text or None
    except Exception:  # noqa: BLE001 —— 摘要失败就保留旧摘要,不影响对话
        log.warning("[summary] LLM 压缩失败,保留旧摘要", exc_info=True)
        return None


def shutdown() -> None:
    _fold_pool.shutdown(wait=True, cancel_futures=False)

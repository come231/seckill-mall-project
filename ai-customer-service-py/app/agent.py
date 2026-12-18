"""手写异步 agent 循环:工具调用 + 只把最终回答逐 token 推给 SSE。

**为什么不用 LangGraph 的预置 agent**:它会把中间过程(工具名、工具结果)也流出来,
而这个接口是给终端用户看的悬浮球。Java 版走 Spring AI 的流式 `content()`,只吐模型产生的
文本增量 —— 这里对齐同一口径:自己管工具循环,自己决定往外发什么。

循环形状(与 OpenAI 兼容协议的 function calling 一致):

    模型 → 有 tool_calls?
      ├─ 有 → 逐个执行 → 把结果作为 ToolMessage 追加 → 回到模型
      └─ 没有 → 结束,已产生的文本就是最终回答

**上下文传递的关键**:工具要读 userId/sessionId,而身份存在 `tools.CTX` 这个 ContextVar 里。
`Tool.ainvoke` 内部走的是 `loop.run_in_executor`,**不复制 contextvars**,线程里读到的会是默认值
(匿名访客)——这是最难查的一类 bug。所以这里不用 `ainvoke`,改用 `asyncio.to_thread(tool.func, …)`,
后者用 `contextvars.copy_context()` 提交,身份能正确带进工作线程。
"""

from __future__ import annotations

import asyncio
import logging

from langchain_core.messages import AIMessage, HumanMessage, SystemMessage, ToolMessage

from app import llm, tools as tools_mod

log = logging.getLogger(__name__)

# 一轮对话里最多几次「模型 → 工具 → 模型」。5 次足够覆盖「先查订单再查商品」这类组合,
# 再多的循环只会烧 token,而且大概率是模型在打转。
MAX_STEPS = 5


def _text(content) -> str:
    """把 chunk.content 归一成字符串。OpenAI 兼容协议下是 str,但多模态会是 list。"""
    if content is None:
        return ""
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        parts = []
        for p in content:
            if isinstance(p, str):
                parts.append(p)
            elif isinstance(p, dict) and p.get("type") == "text":
                parts.append(str(p.get("text") or ""))
        return "".join(parts)
    return str(content)


async def _call_tool(tool, args: dict) -> str:
    """执行一个工具并返回给模型的文本结果。

    参数先过一遍 schema 校验(与 LangChain 自己的行为一致,顺便把模型多给的键剔掉),
    真正的调用走 `asyncio.to_thread` 以便 ContextVar 里的身份能传进工作线程。
    """
    try:
        payload = tool.args_schema.model_validate(args or {}).model_dump()
    except Exception as e:  # noqa: BLE001 —— 参数不合规时把话说清楚,让模型自己改
        log.warning("[agent] 工具参数校验失败 tool=%s args=%s : %s", tool.name, args, e)
        return f"工具参数有误({e}),请调整参数后重试。"
    try:
        out = await asyncio.to_thread(tool.func, **payload)
        return out if isinstance(out, str) else str(out)
    except Exception as e:  # noqa: BLE001 —— 工具内部异常不该打断整轮对话
        log.error("[agent] 工具执行异常 tool=%s : %s", tool.name, e, exc_info=True)
        return f"工具执行失败:{e}"


async def run(system: str, message: str, *, on_token=None) -> str:
    """跑完一轮 agent。`on_token` 非空时,每产生一段文本就回调一次(用于 SSE 逐 token 推送)。

    返回最终回答全文。模型一个字都没吐(且没工具调用)时返回空串,由调用方兜底话术。
    """
    registry = tools_mod.tools_by_name()
    model = llm.client().bind_tools(list(registry.values()))
    messages: list = [SystemMessage(content=system), HumanMessage(content=message)]

    emitted: list[str] = []
    for step in range(MAX_STEPS):
        gathered: AIMessage | None = None
        async for chunk in model.astream(messages):
            gathered = chunk if gathered is None else gathered + chunk
            piece = _text(chunk.content)
            if piece:
                emitted.append(piece)
                if on_token is not None:
                    await on_token(piece)

        if gathered is None:
            return "".join(emitted)

        calls = list(gathered.tool_calls or [])
        if not calls:
            return "".join(emitted)

        # 有工具调用:把这一轮的 AIMessage(含 tool_calls)补进对话,再逐个执行
        messages.append(gathered)
        for call in calls:
            tool = registry.get(call.get("name") or "")
            if tool is None:
                # 模型点名了一个不存在的工具:如实回一句,让它改用可用工具
                result = f"没有名为 {call.get('name')} 的工具。可用工具:{'、'.join(registry)}。"
                log.warning("[agent] 模型调用了未注册的工具 name=%s", call.get("name"))
            else:
                result = await _call_tool(tool, call.get("args") or {})
            messages.append(ToolMessage(content=result, tool_call_id=call.get("id") or ""))

        log.info("[agent] 第 %d 步完成工具调用:%s", step + 1,
                 "、".join(c.get("name") or "" for c in calls))

    # 步数用尽:把已经产出的文本交出去,别让用户等到超时
    log.warning("[agent] 达到最大步数 %d,提前结束并返回已产生的文本", MAX_STEPS)
    return "".join(emitted)

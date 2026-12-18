"""客服运行时配置接口(需 `X-Admin-Key`):模型(地址/密钥/模型名/温度)、RAG 召回、记忆、安全。

改前这些全写死在 application.yml,换 key 或调阈值都得改文件 + 重启。现在落 `ai_setting` 表,
后台页面改完当轮生效 —— 模型配置由 `llm` 模块按**指纹**重建客户端,其余每次读缓存。

语义要点(与 Java 版逐条对齐):
- **留空 = 恢复该项的默认值**;`apiKey` 例外,留空/回传打码值表示「不改」(页面上显示的就是打码值,
  原样提交回来不该把 key 洗掉);
- `anonKeyBySession` 页面上是开关,库里存 `ip`/`session` 两个字符串;**null 必须保持 null**,
  那是「恢复默认」的语义,不能悄悄写成 "ip";
- 有意**不**暴露 `trust-forwarded-for` 与 `max-body-bytes`:前者是部署拓扑问题,
  开错了(前面没有可信代理)等于把限流键交给客户端伪造;后者是防御参数,调大只会削弱防护。
  两者只能改配置文件,改完重启 —— 这是有意的摩擦。
"""

from __future__ import annotations

import logging

from fastapi import APIRouter, Header

from app import config, db, llm, schemas
from app.schemas import SettingsReq

log = logging.getLogger(__name__)

router = APIRouter(prefix="/robot/settings", tags=["settings"])

_admin = Header(default=None, alias="X-Admin-Key")

# 有意不暴露 trust-forwarded-for / max-body-bytes,只能改配置文件
ALL_KEYS = config.SETTING_KEYS
LEGACY_KEYS = config.LEGACY_SETTING_KEYS


def _check_key(key: str | None) -> dict | None:
    if key is None or not key.strip():
        return schemas.error("未提供管理密钥:请在页面顶部输入 X-Admin-Key 后点「保存并加载」", 401)
    if not is_allowed_quiet(key):
        return schemas.error("管理密钥不正确或已失效:请核对,或用超管引导密钥重新签发", 401)
    return None


def is_allowed_quiet(key: str) -> bool:
    from app import security

    try:
        return security.is_admin_allowed(key)
    except Exception:  # noqa: BLE001 —— 鉴权查询失败按拒绝处理(宁可让管理员重试,不可放行)
        log.warning("[setting] 鉴权查询失败", exc_info=True)
        return False


@router.get("")
async def get(x_admin_key: str | None = _admin) -> dict:
    """当前生效配置(含「哪几项被后台覆盖过」,便于页面提示与恢复默认)。"""
    denied = _check_key(x_admin_key)
    if denied:
        return denied

    api_key = config.llm_api_key()
    return schemas.ok(
        {
            "baseUrl": config.llm_base_url(),
            "apiKeyMasked": config.mask(api_key),
            "apiKeyConfigured": bool(api_key and api_key.strip()),
            "model": config.llm_model(),
            "temperature": config.llm_temperature(),
            "ragTopK": config.rag_top_k(),
            "ragMinScore": config.rag_min_score(),
            "ragShowSource": config.rag_show_source(),
            "memoryTokenBudget": config.memory_token_budget(),
            "memorySummaryTokens": config.memory_summary_tokens(),
            "memorySummaryEnabled": config.memory_summary_enabled(),
            "rateLimitEnabled": config.rate_limit_enabled(),
            "rateLimitPerMinute": config.rate_limit_per_minute(),
            "rateLimitWindowSeconds": config.rate_limit_window_seconds(),
            "anonKeyBySession": config.anon_key_mode() == "session",
            "maxMessageChars": config.max_message_chars(),
            "promptInjectionGuard": config.prompt_injection_guard(),
            "overridden": [k for k in ALL_KEYS if db.is_setting_set(k)],
        }
    )


@router.post("")
async def save(req: SettingsReq | None = None, x_admin_key: str | None = _admin) -> dict:
    """保存配置。字段留空 = 恢复该项默认值(apiKey 例外:留空 = 不改)。"""
    denied = _check_key(x_admin_key)
    if denied:
        return denied
    if req is None:
        return schemas.error("请求体不能为空")

    # ---- 区间校验:先全部校验完再落库,避免只写进去一半 ----
    if req.temperature is not None and not (0 <= req.temperature <= 2):
        return schemas.error("temperature 取值范围 0~2")
    if req.ragTopK is not None and not (1 <= req.ragTopK <= 20):
        return schemas.error("检索召回条数取值范围 1~20")
    if req.ragMinScore is not None and not (0 <= req.ragMinScore <= 1):
        return schemas.error("相似度阈值取值范围 0~1")
    if req.memoryTokenBudget is not None and not (0 <= req.memoryTokenBudget <= 32000):
        return schemas.error("记忆 token 预算取值范围 0~32000")
    if req.memorySummaryTokens is not None and not (0 <= req.memorySummaryTokens <= 4000):
        return schemas.error("摘要 token 上限取值范围 0~4000")
    if (req.memorySummaryTokens is not None and req.memoryTokenBudget is not None
            and req.memorySummaryTokens > req.memoryTokenBudget):
        return schemas.error("摘要 token 上限不应超过记忆 token 预算,否则近期消息会被摘要挤空")
    if req.rateLimitPerMinute is not None and not (1 <= req.rateLimitPerMinute <= 1000):
        return schemas.error("每分钟限流次数取值范围 1~1000")
    if req.rateLimitWindowSeconds is not None and not (1 <= req.rateLimitWindowSeconds <= 3600):
        return schemas.error("限流窗口长度取值范围 1~3600 秒")
    if req.maxMessageChars is not None and not (1 <= req.maxMessageChars <= 5000):
        # 上限压着:单条提问过长不仅贵,还会把 system prompt 的预算挤掉、拖慢首字
        return schemas.error("单条提问最大字数取值范围 1~5000")

    db.set_setting("llm.base-url", req.baseUrl, "模型接口地址")
    db.set_setting("llm.model", req.model, "模型名")
    db.set_setting("llm.temperature", _num(req.temperature), "采样温度")
    db.set_setting("rag.top-k", _num(req.ragTopK), "检索召回条数")
    db.set_setting("rag.min-score", _num(req.ragMinScore), "检索相似度阈值")
    db.set_setting("rag.show-source", _num(req.ragShowSource), "回答末尾标注引用来源")
    db.set_setting("memory.token-budget", _num(req.memoryTokenBudget), "单会话注入的历史上下文 token 预算")
    db.set_setting("memory.summary-tokens", _num(req.memorySummaryTokens), "会话摘要最多占的 token 数")
    db.set_setting("memory.summary-enabled", _num(req.memorySummaryEnabled), "自动压缩旧消息为会话摘要")

    db.set_setting("security.rate-limit-enabled", _num(req.rateLimitEnabled), "问答接口限流开关")
    db.set_setting("security.rate-limit-per-minute", _num(req.rateLimitPerMinute), "限流窗口内允许的提问次数")
    db.set_setting("security.rate-limit-window-seconds", _num(req.rateLimitWindowSeconds), "限流窗口长度(秒)")
    # 页面上是开关(直观),库里存 ip/session 两个字符串(可扩展)。
    # 切换 ip → session 只影响**新请求**的分桶键:老键留在 Redis 里等自然过期(有 TTL)。
    db.set_setting("security.anon-key-mode",
                   None if req.anonKeyBySession is None else ("session" if req.anonKeyBySession else "ip"),
                   "匿名访客限流维度")
    db.set_setting("security.max-message-chars", _num(req.maxMessageChars), "单条提问最大字符数")
    db.set_setting("security.prompt-injection-guard", _num(req.promptInjectionGuard),
                   "Prompt 注入防护(中和结构标记 + 越狱命中时加固)")

    # apiKey:打码值/空串来回传说明用户没改,保持原样;真要清空请用 restore
    if req.apiKey is not None and req.apiKey.strip() and not config.is_masked(req.apiKey):
        db.set_setting("llm.api-key", req.apiKey.strip(), "模型 API Key")

    log.info("[setting] 后台更新配置完成,覆盖项=%s", sorted(db.all_settings().keys()))
    return schemas.ok({"saved": True, "overridden": sorted(db.all_settings().keys())})


@router.post("/test")
async def test(req: SettingsReq | None = None, x_admin_key: str | None = _admin) -> dict:
    """测试连接:用提交的(或当前生效的)配置真发一次对话。**不落库** —— 改了还没保存也能先验证。"""
    denied = _check_key(x_admin_key)
    if denied:
        return denied

    import time

    current = config.llm_config()
    # 打码值/留空 = 用当前生效的 key(页面上显示的就是打码值,原样提交回来不该被当成新 key)
    api_key = (current.api_key if (req is None or req.apiKey is None or not req.apiKey.strip()
                                  or config.is_masked(req.apiKey)) else req.apiKey.strip())
    probe = config.LlmConfig(
        base_url=_pick(req.baseUrl if req else None, current.base_url),
        api_key=api_key,
        model=_pick(req.model if req else None, current.model),
        temperature=current.temperature if (req is None or req.temperature is None) else req.temperature,
    )
    if not probe.api_key or not probe.api_key.strip():
        return schemas.error("API Key 为空,请先填写后再测试")

    started = time.monotonic()
    try:
        reply = await llm.client_for(probe).ainvoke("请只回复四个字:连接正常")
        cost_ms = int((time.monotonic() - started) * 1000)
        text = reply.content if isinstance(reply.content, str) else str(reply.content)
        return schemas.ok({"ok": True, "model": probe.model, "costMs": cost_ms,
                           "reply": (text or "").strip()})
    except Exception as e:  # noqa: BLE001 —— 失败原因原样带回:401 是 key 不对、连不上是地址/网络问题
        cost_ms = int((time.monotonic() - started) * 1000)
        log.warning("[setting] 测试连接失败 baseUrl=%s model=%s : %s", probe.base_url, probe.model, e)
        return schemas.error(f"测试失败({cost_ms}ms):{_root_message(e)}")


@router.post("/restore")
async def restore(x_admin_key: str | None = _admin) -> dict:
    """恢复全部运行时配置为默认(api-key 一并清除)。"""
    denied = _check_key(x_admin_key)
    if denied:
        return denied
    for k in ALL_KEYS:
        db.set_setting(k, None)
    # 旧库里存着的 memory.window 若继续生效,会盖掉 token 预算,把记忆变回固定 N 条截断
    for k in LEGACY_KEYS:
        db.set_setting(k, None)
    log.info("[setting] 已恢复全部默认配置")
    return schemas.ok({"restored": True})


def _pick(submitted: str | None, fallback: str) -> str:
    return fallback if (submitted is None or not submitted.strip()) else submitted.strip()


def _num(v) -> str | None:
    return None if v is None else str(v)


def _root_message(e: Exception) -> str:
    """取最内层异常的消息,截到 300 字 —— 堆栈对管理员没意义,原因才有。"""
    t: BaseException = e
    while t.__cause__ is not None and t.__cause__ is not t:
        t = t.__cause__
    msg = str(t).strip() or type(t).__name__
    return msg[:300] + "…" if len(msg) > 300 else msg

"""运行时配置。

优先级:**ai_setting 表 > local-keys.properties > 这里的内置默认值**
(与 Java 版 RuntimeConfig 的口径一致:后台「AI 参数配置」页改的就是 ai_setting 表)。

设置项若要暴露到后台设置页,必须在 :data:`SETTING_KEYS` 里登记——那张表同时是
`/robot/settings` 的读写白名单。
"""

from __future__ import annotations

import logging
import os
from dataclasses import dataclass
from decimal import Decimal
from pathlib import Path
from typing import Any

log = logging.getLogger(__name__)

# ---------------------------------------------------------------- 路径

# ai-customer-service-py/ 目录
BASE_DIR = Path(__file__).resolve().parent.parent

# Java 版所在目录:prompt/skills/faq/ONNX 模型这些**静态资源只在那边维护一份**。
# 不复制过来是为了避免两份资源漂移——改了文案却只改一边,是最难查的一类 bug。
JAVA_RES = BASE_DIR.parent / "ai-customer-service" / "src" / "main" / "resources"

PROMPT_DIR = JAVA_RES / "prompt"
SKILLS_DIR = JAVA_RES / "skills"
FAQ_DIR = JAVA_RES / "faq"
MODEL_DIR = JAVA_RES / "models" / "bge-small-zh-v1.5"

# 本地密钥文件(不入库)
KEYS_FILE = BASE_DIR / "local-keys.properties"

# Chroma 持久化目录(直接读 Java 版已经灌好的向量,不重新嵌)
CHROMA_DIR = BASE_DIR / ".chroma"
CHROMA_COLLECTION = "ai_knowledge"


# ---------------------------------------------------------------- 密钥文件

def _load_properties(path: Path) -> dict[str, str]:
    out: dict[str, str] = {}
    try:
        raw = path.read_text(encoding="utf-8")
    except OSError:
        log.warning("未找到密钥文件 %s;DeepSeek / JWT / master-key 将全部缺省", path)
        return out
    for line in raw.splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        out[k.strip()] = v.strip()
    return out


_FILE_KEYS = _load_properties(KEYS_FILE)


def file_key(name: str, default: str = "") -> str:
    """读 local-keys.properties,并允许环境变量覆盖(便于容器部署)。"""
    env = os.environ.get(name.replace(".", "_").upper())
    if env:
        return env
    return _FILE_KEYS.get(name, default)


# ---------------------------------------------------------------- 数据库 / Redis

MYSQL_HOST = os.environ.get("MYSQL_HOST", "localhost")
MYSQL_PORT = int(os.environ.get("MYSQL_PORT", "3306"))
MYSQL_USER = os.environ.get("MYSQL_USER", "root")
MYSQL_PASSWORD = os.environ.get("MYSQL_PASSWORD", "root")
MYSQL_DB = os.environ.get("MYSQL_DB", "seckill_cloud")

REDIS_HOST = os.environ.get("REDIS_HOST", "localhost")
REDIS_PORT = int(os.environ.get("REDIS_PORT", "6379"))
REDIS_DB = int(os.environ.get("REDIS_DB", "3"))

# 服务端口:与 Spring AI 版(8900)错开,默认 8901,两者可同时启动并通过配置一键切换;
# 如需单跑 8900,可通过环境变量 SERVER_PORT=8900 覆盖。
SERVER_PORT = int(os.environ.get("SERVER_PORT", "8901"))

# 向量库:直连 Java 版已建好的 Chroma(8002)。用 PersistentClient 会另起一份空库,
# 与 Java 版灌进去的向量对不上(表现为「MySQL 里文档都在、检索却永远 0 命中」)。
CHROMA_HOST = os.environ.get("CHROMA_HOST", "localhost")
CHROMA_PORT = int(os.environ.get("CHROMA_PORT", "8002"))


# ---------------------------------------------------------------- 默认值(对应 Java 版 application.yml)

# ---- LLM:DeepSeek 走 OpenAI 兼容协议 ----
DEFAULT_LLM_BASE_URL = "https://api.deepseek.com"
DEFAULT_LLM_MODEL = "deepseek-chat"
DEFAULT_LLM_TEMPERATURE = 0.3

# ---- RAG ----
DEFAULT_RAG_TOP_K = 3
DEFAULT_RAG_MIN_SCORE = 0.6
DEFAULT_RAG_SHOW_SOURCE = True

# ---- 记忆 ----
DEFAULT_MEMORY_TOKEN_BUDGET = 2000
DEFAULT_MEMORY_SUMMARY_TOKENS = 400
DEFAULT_MEMORY_SUMMARY_ENABLED = True

# ---- 安全 ----
DEFAULT_RATE_LIMIT_ENABLED = True
DEFAULT_RATE_LIMIT_PER_MINUTE = 5
DEFAULT_RATE_LIMIT_WINDOW_SECONDS = 60
DEFAULT_ANON_KEY_MODE = "ip"  # ip | session
DEFAULT_MAX_MESSAGE_CHARS = 500
DEFAULT_PROMPT_INJECTION_GUARD = True

# 只在 yml 里、不开放到设置页(与 Java 版一致)
MAX_BODY_BYTES = 65536
TRUST_FORWARDED_FOR = False

# 共享管理密钥默认有效期(小时);0 = 不过期。对应 application.yml robot.key-default-expire-hours
DEFAULT_KEY_EXPIRE_HOURS = 24


def _setting(name: str, default: Any) -> Any:
    from app import db  # 延迟导入:避免 config 与 db 循环引用

    raw = db.get_setting(name)
    if raw is None or raw == "":
        return default
    return raw


def _as_int(raw: Any, default: int) -> int:
    try:
        return int(raw)
    except (TypeError, ValueError):
        return default


def _as_float(raw: Any, default: float) -> float:
    try:
        return float(raw)
    except (TypeError, ValueError):
        return default


def _as_bool(raw: Any, default: bool) -> bool:
    if isinstance(raw, bool):
        return raw
    return str(raw).strip().lower() in ("true", "1", "yes", "on")


# ---------------------------------------------------------------- 设置项白名单

SETTING_KEYS = (
    "llm.base-url",
    "llm.api-key",
    "llm.model",
    "llm.temperature",
    "rag.top-k",
    "rag.min-score",
    "rag.show-source",
    "memory.token-budget",
    "memory.summary-tokens",
    "memory.summary-enabled",
    "security.rate-limit-enabled",
    "security.rate-limit-per-minute",
    "security.rate-limit-window-seconds",
    "security.anon-key-mode",
    "security.max-message-chars",
    "security.prompt-injection-guard",
)

# 历史遗留键:restore 时要一并清掉,否则会一直盖住默认值
LEGACY_SETTING_KEYS = ("memory.window",)


# ---------------------------------------------------------------- 读配置

def llm_base_url() -> str:
    return str(_setting("llm.base-url", DEFAULT_LLM_BASE_URL))


def llm_api_key() -> str:
    return str(_setting("llm.api-key", file_key("deepseek.api-key")))


def llm_model() -> str:
    return str(_setting("llm.model", DEFAULT_LLM_MODEL))


def llm_temperature() -> float:
    return _as_float(_setting("llm.temperature", DEFAULT_LLM_TEMPERATURE), DEFAULT_LLM_TEMPERATURE)


def llm_overridden() -> bool:
    """只要有任意一项模型配置来自 ai_setting 表,就走手工构建的客户端。"""
    from app import db

    return any(db.get_setting(k) not in (None, "") for k in ("llm.base-url", "llm.api-key", "llm.model"))


def llm_fingerprint() -> str:
    """配置指纹:变了才重建客户端,否则每轮对话都会新建一个 SDK 实例。"""
    return "|".join((llm_base_url(), llm_api_key(), llm_model(), repr(llm_temperature())))


def rag_top_k() -> int:
    return _as_int(_setting("rag.top-k", DEFAULT_RAG_TOP_K), DEFAULT_RAG_TOP_K)


def rag_min_score() -> float:
    return _as_float(_setting("rag.min-score", DEFAULT_RAG_MIN_SCORE), DEFAULT_RAG_MIN_SCORE)


def rag_show_source() -> bool:
    return _as_bool(_setting("rag.show-source", DEFAULT_RAG_SHOW_SOURCE), DEFAULT_RAG_SHOW_SOURCE)


def memory_token_budget() -> int:
    return _as_int(_setting("memory.token-budget", DEFAULT_MEMORY_TOKEN_BUDGET), DEFAULT_MEMORY_TOKEN_BUDGET)


def memory_summary_tokens() -> int:
    return _as_int(_setting("memory.summary-tokens", DEFAULT_MEMORY_SUMMARY_TOKENS), DEFAULT_MEMORY_SUMMARY_TOKENS)


def memory_summary_enabled() -> bool:
    return _as_bool(_setting("memory.summary-enabled", DEFAULT_MEMORY_SUMMARY_ENABLED), DEFAULT_MEMORY_SUMMARY_ENABLED)


def rate_limit_enabled() -> bool:
    return _as_bool(_setting("security.rate-limit-enabled", DEFAULT_RATE_LIMIT_ENABLED), DEFAULT_RATE_LIMIT_ENABLED)


def rate_limit_per_minute() -> int:
    return _as_int(
        _setting("security.rate-limit-per-minute", DEFAULT_RATE_LIMIT_PER_MINUTE),
        DEFAULT_RATE_LIMIT_PER_MINUTE,
    )


def rate_limit_window_seconds() -> int:
    return _as_int(
        _setting("security.rate-limit-window-seconds", DEFAULT_RATE_LIMIT_WINDOW_SECONDS),
        DEFAULT_RATE_LIMIT_WINDOW_SECONDS,
    )


def anon_key_mode() -> str:
    return str(_setting("security.anon-key-mode", DEFAULT_ANON_KEY_MODE))


def max_message_chars() -> int:
    return _as_int(_setting("security.max-message-chars", DEFAULT_MAX_MESSAGE_CHARS), DEFAULT_MAX_MESSAGE_CHARS)


def prompt_injection_guard() -> bool:
    return _as_bool(
        _setting("security.prompt-injection-guard", DEFAULT_PROMPT_INJECTION_GUARD),
        DEFAULT_PROMPT_INJECTION_GUARD,
    )


def key_expire_hours_default() -> int:
    """共享管理密钥默认有效期(小时)。不走 ai_setting(与 Java 版的 RobotProperties 一致)。"""
    return _as_int(os.environ.get("ROBOT_KEY_DEFAULT_EXPIRE_HOURS", DEFAULT_KEY_EXPIRE_HOURS),
                   DEFAULT_KEY_EXPIRE_HOURS)


# ---------------------------------------------------------------- 密钥打码

def mask(value: str | None) -> str:
    """与 Java 版同款打码:长度 ≤10 全打码,否则保留前 6 后 4。"""
    if not value:
        return ""
    if len(value) <= 10:
        return "****"
    return f"{value[:6]}****{value[-4:]}"


def is_masked(value: str | None) -> bool:
    return bool(value) and "****" in value


# ---------------------------------------------------------------- 当前时间

import datetime as _dt
import zoneinfo as _zi

MALL_ZONE = _zi.ZoneInfo("Asia/Shanghai")
WEEKDAY_NAMES = ("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")


@dataclass(frozen=True)
class LlmConfig:
    base_url: str
    api_key: str
    model: str
    temperature: float


def llm_config() -> LlmConfig:
    return LlmConfig(llm_base_url(), llm_api_key(), llm_model(), llm_temperature())

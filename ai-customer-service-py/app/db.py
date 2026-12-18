"""MySQL 访问层(复用 Java 版早已建好的 seckill_cloud 库)。

设计口径与 Java 版一致:
- **全部走绑定参数**,不做字符串拼 SQL(堆叠注入的唯一开关就是拼串)。
- 表结构不在这里改;只有 ai_setting 需要兜底建表(与 Java 版 SettingService 同款)。
- ai_sys_config 是遗留分支的表,不用。
"""

from __future__ import annotations

import logging
from contextlib import contextmanager
from typing import Any, Iterator, Sequence

import pymysql
from pymysql.cursors import DictCursor

from app import config

log = logging.getLogger(__name__)

# ai_setting 的进程内缓存。写操作后必须 reload,否则设置页改完不生效。
_setting_cache: dict[str, str] = {}
_setting_loaded = False


def connect() -> pymysql.connections.Connection:
    return pymysql.connect(
        host=config.MYSQL_HOST,
        port=config.MYSQL_PORT,
        user=config.MYSQL_USER,
        password=config.MYSQL_PASSWORD,
        database=config.MYSQL_DB,
        charset="utf8mb4",
        cursorclass=DictCursor,
        autocommit=True,
        # 与 Java 侧 JDBC 的 serverTimezone=Asia/Shanghai 对齐
        init_command="SET time_zone = '+08:00'",
    )


@contextmanager
def cursor() -> Iterator[DictCursor]:
    conn = connect()
    try:
        with conn.cursor() as cur:
            yield cur
    finally:
        conn.close()


def query_all(sql: str, args: Sequence[Any] = ()) -> list[dict[str, Any]]:
    with cursor() as cur:
        cur.execute(sql, args)
        return list(cur.fetchall())


def query_one(sql: str, args: Sequence[Any] = ()) -> dict[str, Any] | None:
    with cursor() as cur:
        cur.execute(sql, args)
        return cur.fetchone()


def execute(sql: str, args: Sequence[Any] = ()) -> int:
    with cursor() as cur:
        return cur.execute(sql, args)


def execute_insert(sql: str, args: Sequence[Any] = ()) -> int:
    """执行 INSERT 并返回自增主键。"""
    with cursor() as cur:
        cur.execute(sql, args)
        return int(cur.lastrowid or 0)


# ---------------------------------------------------------------- ai_setting

_SETTING_DDL = """
CREATE TABLE IF NOT EXISTS ai_setting (
    setting_key   VARCHAR(64)  NOT NULL COMMENT '配置键,如 llm.model / rag.top-k',
    setting_value VARCHAR(512) DEFAULT NULL COMMENT '配置值(文本)',
    remark        VARCHAR(255) DEFAULT NULL COMMENT '备注',
    update_time   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (setting_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服运行时配置(模型/RAG/记忆)'
"""


def init_setting_table() -> None:
    try:
        execute(_SETTING_DDL)
    except Exception:  # noqa: BLE001 —— 建表失败不该拦住启动,回落到默认值即可
        log.warning("ai_setting 建表失败,运行时配置将全部回落默认值", exc_info=True)


def reload_settings() -> None:
    """把 ai_setting 全量读进缓存。空值不载入(空=恢复默认)。"""
    global _setting_loaded
    try:
        rows = query_all("SELECT setting_key, setting_value FROM ai_setting")
        _setting_cache.clear()
        for r in rows:
            v = r.get("setting_value")
            if v is not None and str(v).strip() != "":
                _setting_cache[str(r["setting_key"])] = str(v)
        _setting_loaded = True
    except Exception:  # noqa: BLE001
        log.warning("读取 ai_setting 失败,运行时配置回落默认值", exc_info=True)


def get_setting(key: str) -> str | None:
    if not _setting_loaded:
        reload_settings()
    return _setting_cache.get(key)


def is_setting_set(key: str) -> bool:
    return get_setting(key) not in (None, "")


def set_setting(key: str, value: str | None, remark: str | None = None) -> None:
    """null/空串 = 删除该键(恢复默认值),与 Java 版 SettingService.set 一致。"""
    if value is None or str(value).strip() == "":
        execute("DELETE FROM ai_setting WHERE setting_key = %s", (key,))
        _setting_cache.pop(key, None)
        return
    execute(
        "INSERT INTO ai_setting (setting_key, setting_value, remark) VALUES (%s, %s, %s) "
        "ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), "
        "remark = COALESCE(VALUES(remark), remark)",
        (key, str(value), remark),
    )
    _setting_cache[key] = str(value)


def all_settings() -> dict[str, str]:
    if not _setting_loaded:
        reload_settings()
    return dict(_setting_cache)

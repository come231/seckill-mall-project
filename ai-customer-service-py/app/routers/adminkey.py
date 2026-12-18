"""管理密钥轮换接口(需 `X-Master-Key` = `robot.master-key`,仅超管持有,不入库/不入仓)。

轮换后旧共享钥立即作废;新钥明文**仅在此返回一次**,由超管分发给其它管理员。
库中只存 sha256。

鉴权失败同样是 HTTP 200 + body `code=403`(与知识/设置接口同一套前端契约)。
"""

from __future__ import annotations

import logging
import secrets
from datetime import datetime, timedelta

from fastapi import APIRouter, Header

from app import config, db, schemas, security
from app.schemas import GenReq

log = logging.getLogger(__name__)

router = APIRouter(prefix="/robot/admin-key", tags=["admin-key"])

_master = Header(default=None, alias="X-Master-Key")

# 生成的共享钥为 32 位十六进制
RAW_HEX_CHARS = 32


def _is_master(raw: str | None) -> bool:
    return security.is_master_key(raw)


@router.post("/generate")
async def generate(req: GenReq | None = None, x_master_key: str | None = _master) -> dict:
    """轮换生成新的共享管理密钥(旧钥作废)。"""
    if not _is_master(x_master_key):
        return schemas.error("需要超级管理员引导密钥(X-Master-Key)", 403)

    expire_hours = config.key_expire_hours_default() if (req is None or req.expireHours is None) \
        else req.expireHours
    expire_at = None
    if expire_hours and expire_hours > 0:
        expire_at = datetime.now() + timedelta(hours=expire_hours)

    remark = None if (req is None or not (req.remark or "").strip()) else req.remark.strip()

    db.execute("UPDATE ai_admin_key SET status = 0 WHERE status = 1")
    raw = secrets.token_hex(RAW_HEX_CHARS // 2)
    db.execute(
        "INSERT INTO ai_admin_key (key_hash, remark, expire_time, status) VALUES (%s, %s, %s, 1)",
        (security.sha256_hex(raw), remark,
         expire_at.strftime("%Y-%m-%d %H:%M:%S") if expire_at else None),
    )
    log.info("[admin-key] 已轮换共享管理密钥 expire=%s remark=%s",
             expire_at.isoformat() if expire_at else "不过期", remark)
    return schemas.ok({
        "adminKey": raw,
        "expireTime": expire_at.isoformat() if expire_at else None,
    })


@router.get("/status")
async def status(x_master_key: str | None = _master) -> dict:
    """当前有效共享钥摘要(不含明文,供超管查看有效期)。"""
    if not _is_master(x_master_key):
        return schemas.error("需要超级管理员引导密钥(X-Master-Key)", 403)

    rows = db.query_all(
        "SELECT id, remark, expire_time AS expire_time, create_time AS create_time "
        "FROM ai_admin_key WHERE status = 1 ORDER BY id DESC"
    )
    active = []
    for r in rows:
        exp = r.get("expire_time")
        ct = r.get("create_time")
        active.append({
            "id": int(r["id"]),
            "remark": r.get("remark"),
            "expireTime": exp.strftime("%Y-%m-%d %H:%M:%S") if exp else None,
            "createTime": ct.strftime("%Y-%m-%d %H:%M:%S") if ct else None,
        })
    master = config.file_key("robot.master-key")
    return schemas.ok({
        "masterKeyConfigured": bool(master and master.strip()),
        "activeKeys": active,
        "count": len(active),
    })


@router.get("/config")
async def public_config() -> dict:
    """引导密钥的配置摘要(**免鉴权**,只回「配没配」和打码提示,不含明文)。

    故意开放:后台管理员在「到底该输哪把密钥」这件事上完全没有线索时,连求助都无从下手。
    这里只泄露「存在性」和首尾几位,换来的是可自助排查。
    """
    master = config.file_key("robot.master-key")
    configured = bool(master and master.strip())
    return schemas.ok({
        "masterKeyConfigured": configured,
        "masterKeyHint": config.mask(master) if configured else None,
        "masterKeySource": "local-keys.properties → robot.master-key",
        "keyDefaultExpireHours": config.key_expire_hours_default(),
    })

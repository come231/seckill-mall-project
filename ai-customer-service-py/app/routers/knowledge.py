"""知识库管理接口(需 `X-Admin-Key`:引导密钥或未过期的有效共享钥)。

⚠ **鉴权失败返回 HTTP 200 + body `code=401`**,不是 HTTP 401 —— 前端的
`robotReq` 拦截器只看 `res.code`,用真 401 会让管理页报「请求失败」而不是提示补密钥。

错误文案按原因分开写:原来三种情况共用一句「密钥错误、已过期或未授权」,
管理员根本分不清是自己没填、填错了,还是共享钥被轮换作废了,只能反复试。
"""

from __future__ import annotations

import logging

from fastapi import APIRouter, Header

from app import kb, schemas, security
from app.schemas import ManualReq

log = logging.getLogger(__name__)

router = APIRouter(prefix="/robot/knowledge", tags=["knowledge"])

_admin = Header(default=None, alias="X-Admin-Key")


def _check_key(key: str | None) -> dict | None:
    """通过返回 None;不通过返回可直接返回给前端的 Result 体(HTTP 仍是 200)。"""
    if key is None or not key.strip():
        return schemas.error("未提供管理密钥:请在页面顶部输入 X-Admin-Key 后点「保存并加载」", 401)
    if security.is_admin_allowed(key):
        return None
    # 命中过历史共享钥 = 就是被轮换/过期了,可以直接说清楚
    if security.is_revoked_or_expired(key):
        return schemas.error("该管理密钥已过期或已被轮换作废:请用「密钥管理(超管)」签发新钥,或改用引导密钥", 401)
    return schemas.error("管理密钥不正确:请核对密钥,或用「密钥管理(超管)」重新签发", 401)


@router.get("/list")
async def list_docs(x_admin_key: str | None = _admin) -> dict:
    """列出知识文档源。"""
    denied = _check_key(x_admin_key)
    return denied if denied else schemas.ok(kb.list_docs())


@router.get("/stats")
async def stats(x_admin_key: str | None = _admin) -> dict:
    """各来源文档统计(含总 chunk 数)。"""
    denied = _check_key(x_admin_key)
    return denied if denied else schemas.ok(kb.stats())


@router.post("/manual")
async def manual(req: ManualReq | None = None, x_admin_key: str | None = _admin) -> dict:
    """手工录入一篇文档 {title, content}。"""
    denied = _check_key(x_admin_key)
    if denied:
        return denied
    if req is None or not (req.title or "").strip() or not (req.content or "").strip():
        return schemas.error("title 与 content 不能为空")
    try:
        doc_id = kb.ingest(req.title.strip(), kb.SOURCE_MANUAL, None, req.content.strip())
        return schemas.ok({"docId": doc_id})
    except security.UnsafeContentError as e:
        # 校验真正生效的地方是 kb.ingest(唯一入口,三条来源都过),这里只是把
        # 「内容不安全」这个可预期的业务拒绝翻译成 code=400 + 可读文案,别让它冒成 500。
        log.warning("[knowledge] 手工录入被拒: %s", e)
        return schemas.error(str(e), 400)


@router.delete("/{doc_id}")
async def delete(doc_id: int, x_admin_key: str | None = _admin) -> dict:
    """删除文档(同步清向量)。"""
    denied = _check_key(x_admin_key)
    if denied:
        return denied
    kb.remove(doc_id)
    return schemas.ok({"deleted": True, "docId": doc_id})


@router.post("/seed")
async def seed(x_admin_key: str | None = _admin) -> dict:
    """载入 FAQ 种子(可重复执行,先清后写)。"""
    denied = _check_key(x_admin_key)
    if denied:
        return denied
    return schemas.ok({"seeded": kb.seed_faq()})


@router.post("/sync/product")
async def sync_product(x_admin_key: str | None = _admin) -> dict:
    """商品知识全量同步(替换式)。阶段 1 商品服务未接入,返回 synced=0 且不动旧文档。"""
    denied = _check_key(x_admin_key)
    if denied:
        return denied
    return schemas.ok({"synced": kb.sync_products()})


@router.post("/reindex")
async def reindex(x_admin_key: str | None = _admin) -> dict:
    """重建向量索引:用 MySQL 里的文档原文把 Chroma 向量重写一遍(替换式)。

    向量库被清空/换实例后可一键恢复,不用把 FAQ、商品知识重新录一遍。
    """
    denied = _check_key(x_admin_key)
    if denied:
        return denied
    before = kb.count_docs()
    rebuilt = kb.reindex_from_db()
    return schemas.ok({"docsInDb": before, "reindexed": rebuilt})

"""知识库:切块、摄入、检索、FAQ 种子、商品同步、索引自愈。

数据双写(与 Java 版 KbService 一致):
- MySQL `ai_knowledge_doc`:文档源,一行一篇,供管理端列表/删除;
- Chroma collection `ai_knowledge`:每篇按 `chunk` 切成 N 块、每块一个向量,
  metadata 带 `kbDocId`(= MySQL 行 id),所以可以按篇精确删向量。

**打分口径必须与 Java 版一致**:Spring AI 的 ChromaVectorStore 直接用
`score = 1.0 - distance`(不做余弦换算),再拿 `score >= min-score` 过滤 ——
这是反编译 `spring-ai-chroma-store:1.1.8` 的 `doSimilaritySearch` 得到的结论。
distance 原样取自 Chroma 响应,所以只要 embedding 向量一致,两侧命中结果就一致。
"""

from __future__ import annotations

import logging
import threading
import time
from dataclasses import dataclass
from typing import Any

from app import config, db, embedding, security

log = logging.getLogger(__name__)

META_KB_DOC_ID = "kbDocId"
SOURCE_MANUAL = "manual"
SOURCE_SEED = "seed"
SOURCE_PRODUCT = "product"

FAQ_FILE = config.FAQ_DIR / "seckill-faq.md"

# 目标块长度 / 相邻块重叠(字符),与 Java 版 KbChunking 常量一致
TARGET_LENGTH = 260
OVERLAP = 40

# Chroma 里的 tenant/database:Spring AI 1.1.8 的自动装配默认落在
# SpringAiTenant/SpringAiDatabase(不是 Chroma 自带的 default_tenant/default_database),
# 自己拼一份副本去连只会连到空库,把「库好好的」误判成「库没了」。
_TENANT_CANDIDATES = (
    ("SpringAiTenant", "SpringAiDatabase"),
    ("default_tenant", "default_database"),
)

# 向量库不可用时的熔断:10s 内不再重连,避免每个请求都先卡满连接超时
_BREAKER_SECONDS = 10.0


@dataclass(frozen=True)
class RetrievedChunk:
    content: str
    title: str
    source_type: str
    ref_id: int
    kb_doc_id: str
    score: float | None


# ---------------------------------------------------------------- 切块

def chunk(text: str | None, target: int = TARGET_LENGTH, overlap: int = OVERLAP) -> list[str]:
    """按段落聚合切块,块长尽量接近 target,相邻块保留 overlap 字符重叠。

    中文按字符切即可(UTF-16 一个 char 对 BMP 汉字),与 Java 版逐行等价。
    """
    if not text or not text.strip():
        return []
    body = text.replace("\r\n", "\n").strip()
    paragraphs = _split_paragraphs(body)

    result: list[str] = []
    buffer = ""
    for p in paragraphs:
        if buffer and len(buffer) + len(p) > target:
            buffer = _flush(buffer, result, overlap)
        if len(p) > target:
            # 单段过长:按 target-overlap 硬切(注意硬切不参与 buffer 重叠)
            for piece in _hard_split(p, target, overlap):
                piece = piece.strip()
                if piece:
                    result.append(piece)
        else:
            buffer = f"{buffer}\n{p}" if buffer else p
    if buffer:
        _flush(buffer, result, overlap)
    return result


def _split_paragraphs(body: str) -> list[str]:
    """按空行切段落,并把过短的段落并到一起(避免一堆单行碎块)。"""
    import re

    out: list[str] = []
    cur = ""
    for raw in re.split(r"\n\s*\n", body):
        t = re.sub(r"\n+", "\n", raw).strip()
        if not t:
            continue
        if cur and len(cur) + len(t) > TARGET_LENGTH:
            out.append(cur)
            cur = ""
        cur = f"{cur}\n{t}" if cur else t
    if cur:
        out.append(cur)
    return out


def _flush(buffer: str, out: list[str], overlap: int) -> str:
    """刷出一块,并返回「尾部 overlap 字符」作为下一块的起始 buffer。"""
    block = buffer.strip()
    if block:
        out.append(block)
    return block[-overlap:] if overlap > 0 and block else ""


def _hard_split(p: str, target: int, overlap: int) -> list[str]:
    pieces: list[str] = []
    i = 0
    n = len(p)
    while i < n:
        end = min(n, i + target)
        piece = p[i:end].strip()
        if piece:
            pieces.append(piece)
        i = max(i + 1, end - overlap)
        if i >= n:
            break
    return pieces


# ---------------------------------------------------------------- Chroma 连接

_collection: Any = None
_collection_fp: tuple | None = None
_ready = False
_degraded_until = 0.0
_lock = threading.Lock()

# 实际连上的 tenant/database(候选表里可能第一组就失败)。删除 collection 这类
# 「绕过 _connect() 直接找客户端」的操作必须用同一组,否则会去另一个库里删了个寂寞。
_tenant = _TENANT_CANDIDATES[0][0]
_database = _TENANT_CANDIDATES[0][1]


def _connected_tenant() -> str:
    return _tenant


def _connected_database() -> str:
    return _database


def _connect():
    """取 collection 句柄(带熔断)。拿不到返回 None,调用方按「检索 0 命中」处理。"""
    # 少声明一个就会出现「第一次调用成功、第二次起 UnboundLocalError」——
    # 赋值会把它变成局部名,而读取发生在赋值之前的那次短路判断里。
    global _collection, _collection_fp, _ready, _degraded_until, _tenant, _database
    fp = (config.CHROMA_HOST, config.CHROMA_PORT, config.CHROMA_COLLECTION)
    if _ready and _collection_fp == fp:
        return _collection
    if time.monotonic() < _degraded_until:
        return None

    with _lock:
        if _ready and _collection_fp == fp:
            return _collection
        if time.monotonic() < _degraded_until:
            return None
        try:
            import chromadb

            last: Exception | None = None
            for tenant, database in _TENANT_CANDIDATES:
                try:
                    client = chromadb.HttpClient(
                        host=config.CHROMA_HOST,
                        port=config.CHROMA_PORT,
                        tenant=tenant,
                        database=database,
                    )
                    # embedding_function=None:向量一律由本地 ONNX 模型算好后显式传入,
                    # 不传 None 的话 chromadb 会去下载它自带的 MiniLM。
                    #
                    # **必须显式声明 cosine 空间**:不声明时 Chroma 按默认 l2 建库,而 Java 版
                    # (Spring AI)建的是 cosine —— 一旦这行代码先于 Java 版落库,后续所有写入
                    # 都落进一个 l2 索引里,`1 - distance` 的口径随之失真。metadata 是 Spring AI
                    # 用的老写法,configuration 是 Chroma 1.x 的新写法,两个都传以对齐双方。
                    col = client.get_or_create_collection(
                        config.CHROMA_COLLECTION,
                        embedding_function=None,
                        metadata={"hnsw:space": "cosine"},
                        configuration={"hnsw": {"space": "cosine"}},
                    )
                    _collection = col
                    _collection_fp = fp
                    _ready = True
                    _degraded_until = 0.0
                    _tenant = tenant
                    _database = database
                    log.info(
                        "[kb] 已连接 Chroma %s:%s tenant=%s database=%s collection=%s",
                        config.CHROMA_HOST, config.CHROMA_PORT, tenant, database,
                        config.CHROMA_COLLECTION,
                    )
                    return col
                except Exception as e:  # noqa: BLE001 —— 换下一个 tenant/database 组合再试
                    last = e
            raise last if last else RuntimeError("Chroma 不可用")
        except Exception as e:  # noqa: BLE001
            _degraded_until = time.monotonic() + _BREAKER_SECONDS
            log.warning(
                "[kb] Chroma 不可用(%s),%.0fs 内不重试;知识检索暂时返回 0 命中",
                e, _BREAKER_SECONDS,
            )
            return None


# ---------------------------------------------------------------- 摄入 / 删除

def ingest(title: str, source_type: str, ref_id: int | None, content: str) -> int:
    """摄入一篇文档:先落库取 id → 切块 → 写向量 → 回填 chunk_count。

    写向量失败就回滚该行,不留「无向量」的空文档(它会一直出现在管理端列表里却搜不到)。
    """
    # XSS 强校验挂在这唯一入口上,覆盖手工录入 / FAQ 种子 / 商品同步三条来源。
    # 商品那条尤其需要:商品名与描述来自商城库,同样会经 RAG 变成模型回答再被前端渲染。
    security.assert_safe_for_knowledge("知识标题", title)
    security.assert_safe_for_knowledge("知识正文", content)

    doc_id = _insert_doc(title, source_type, ref_id, content)
    chunks = chunk(content)
    try:
        _add_chunk_vectors(doc_id, title, source_type, ref_id, chunks)
        db.execute("UPDATE ai_knowledge_doc SET chunk_count = %s WHERE id = %s", (len(chunks), doc_id))
        log.info("[kb] ingest doc id=%s title=%s source=%s ref=%s chunks=%d",
                 doc_id, title, source_type, ref_id, len(chunks))
        return doc_id
    except Exception as e:  # noqa: BLE001
        log.warning("[kb] ingest 写向量失败,回滚行 id=%s title=%s : %s", doc_id, title, e)
        db.execute("DELETE FROM ai_knowledge_doc WHERE id = %s", (doc_id,))
        raise RuntimeError(f"知识摄入失败: {e}") from e


def _insert_doc(title: str, source_type: str, ref_id: int | None, content: str) -> int:
    return db.execute_insert(
        "INSERT INTO ai_knowledge_doc(title, source_type, ref_id, content, chunk_count, status) "
        "VALUES (%s, %s, %s, %s, 0, 'active')",
        (title, source_type, ref_id, content),
    )


def _add_chunk_vectors(doc_id: int, title: str, source_type: str, ref_id: int | None,
                       chunks: list[str]) -> None:
    """每块一个向量。id 显式给 kb-<docId>-<idx>,metadata 全带 kbDocId 以便整篇删除。"""
    if not chunks:
        return
    col = _connect()
    if col is None:
        raise RuntimeError("向量库不可用")
    vectors = embedding.embed(chunks)
    col.upsert(
        ids=[f"kb-{doc_id}-{i}" for i in range(len(chunks))],
        documents=chunks,
        embeddings=vectors,
        metadatas=[
            {
                "kbDocId": str(doc_id),  # 与 Java 版一致:存字符串
                "sourceType": source_type,
                "title": title,
                "refId": ref_id if ref_id is not None else 0,
                "chunkIndex": i,
            }
            for i in range(len(chunks))
        ],
    )


def remove(doc_id: int) -> None:
    """删除一篇文档:先删向量(整篇),再删行。"""
    _delete_vectors(doc_id)
    db.execute("DELETE FROM ai_knowledge_doc WHERE id = %s", (doc_id,))
    log.info("[kb] remove doc id=%s", doc_id)


def _delete_vectors(doc_id: int) -> None:
    """只删向量、保留 MySQL 行(重建索引时先清后写)。失败只告警,不阻断删行。"""
    col = _connect()
    if col is None:
        return
    try:
        col.delete(where={META_KB_DOC_ID: str(doc_id)})
    except Exception as e:  # noqa: BLE001
        log.warning("[kb] 删除向量失败 docId=%s : %s", doc_id, e)


def remove_by_source(source_type: str) -> int:
    """删除某数据源的全部文档(可重复 seed / 商品全量重同步)。返回删除行数。"""
    rows = db.query_all("SELECT id FROM ai_knowledge_doc WHERE source_type = %s", (source_type,))
    for r in rows:
        remove(int(r["id"]))
    log.info("[kb] removeBySource source=%s removed=%d", source_type, len(rows))
    return len(rows)


# ---------------------------------------------------------------- 索引自愈 / 重建

def reindex_from_db() -> int:
    """用 MySQL 里的文档原文重建向量索引(替换式,可重复执行)。

    为什么需要它:向量库与文档源是两套存储,任一边丢了都会出现「文档明明在、
    检索却永远 0 命中」的静默故障 —— 客服会一路答"没有查到依据",而非报错。

    **整库重建而不是逐篇覆写**:逐篇 delete + add 只能修「向量内容不对」,修不了
    「ANN 索引本身坏了」—— 2026-10-12 实测遇到过:库里 58 条向量逐条比对余弦都是
    1.0000(N 维正确、和 Java 侧同源),但 `query` 返回的近邻连在自己算的余弦排序里
    都进不了前 5,真实命中反而永远够不到阈值。把同一批向量原样灌进一个**新建的**
    collection 后立刻恢复正常,说明坏的是旧 collection 的 HNSW 图。此时只有
    drop + recreate 才是真重建。
    """
    rows = db.query_all(
        "SELECT id, title, source_type, ref_id, content FROM ai_knowledge_doc "
        "WHERE status = 'active' AND content IS NOT NULL AND content <> '' ORDER BY id"
    )
    dropped = _drop_collection()
    ok = 0
    for row in rows:
        doc_id = int(row["id"])
        title = _str(row.get("title"))
        source_type = _str(row.get("source_type"))
        raw_ref = row.get("ref_id")
        ref_id = int(raw_ref) if raw_ref is not None else None
        try:
            chunks = chunk(_str(row.get("content")))
            if not chunks:
                continue
            if not dropped:
                # drop 没成功(权限/版本差异)时退回逐篇覆写:至少能把内容对齐
                _delete_vectors(doc_id)
            _add_chunk_vectors(doc_id, title, source_type, ref_id, chunks)
            db.execute("UPDATE ai_knowledge_doc SET chunk_count = %s WHERE id = %s",
                       (len(chunks), doc_id))
            ok += 1
        except Exception as e:  # noqa: BLE001
            log.warning("[kb] 重建向量失败 docId=%s title=%s : %s", doc_id, title, e)
    log.info("[kb] reindexFromDb 完成,重建 %d/%d 篇(drop=%s)", ok, len(rows), dropped)
    return ok


def _drop_collection() -> bool:
    """丢掉并重建 collection(只为拿到一个全新的 ANN 索引)。

    只删 collection,不动 MySQL —— 文档源永远以 MySQL 为准。重建走 `_connect()` 同一条
    路径,保证 cosine 空间与 tenant/database 口径和正常连接完全一致。
    """
    with _lock:
        try:
            import chromadb

            client = chromadb.HttpClient(
                host=config.CHROMA_HOST, port=config.CHROMA_PORT,
                tenant=_connected_tenant(), database=_connected_database(),
            )
            client.delete_collection(config.CHROMA_COLLECTION)
        except Exception as e:  # noqa: BLE001 —— 删不掉就退回逐篇覆写,不阻断重建
            log.warning("[kb] 删除 collection 失败,退回逐篇覆写重建: %s", e)
            return False
        finally:
            # 句柄作废,下次 _connect() 重新建库
            globals()["_collection"] = None
            globals()["_collection_fp"] = None
            globals()["_ready"] = False
            globals()["_degraded_until"] = 0.0
    try:
        return _connect() is not None
    except Exception as e:  # noqa: BLE001
        log.warning("[kb] 重建 collection 失败: %s", e)
        return False


def count_docs() -> int:
    row = db.query_one(
        "SELECT COUNT(*) AS n FROM ai_knowledge_doc "
        "WHERE status = 'active' AND content IS NOT NULL AND content <> ''"
    )
    return int((row or {}).get("n") or 0)


_PROBE_QUERY = "退换货"
# 探针命中分下限:健康库里「退换货」实测 0.6558 且落在《退换货政策》上;
# 索引坏掉时实测只有 ~0.28。取 0.5 与 min-score 取小,既不会因为管理员把
# min-score 调到 0.9 就每次启动都重建,也能稳稳卡住「图坏了」这一档。
_PROBE_MIN_SCORE = 0.5


def vector_index_alive() -> bool:
    """向量库是否还有**可用**内容(不只是「非空」)。

    为什么不能只看「有没有返回 id」:2026-10-12 实测遇到过一种坏法 —— 库里 58 条向量
    逐条比对都正确,但 `query` 返回的近邻是错的,真实命中永远排在返回列表之外。
    此时「有 id 返回」的探针会判定健康,自愈不触发,而检索侧永远 0 命中:管理员看到的是
    「文档都在、客服就是不引用」。所以探针必须要求命中分过线。

    返回 False 的四种情况:连不上 / collection 不存在 / 库空 / 最近邻分低于下限。
    """
    col = _connect()
    if col is None:
        return False
    try:
        res = col.query(
            query_embeddings=[list(embedding.embed_query_cached(_PROBE_QUERY))],
            n_results=1,
            include=["distances"],
        )
        dists = _first(res, "distances")
        if not dists:
            return False
        score = 1.0 - float(dists[0])
        floor = min(config.rag_min_score(), _PROBE_MIN_SCORE)
        if score < floor:
            log.warning("[kb] 向量库探针命中分仅 %.4f(< %.2f),近邻结果不可信,按『索引需重建』处理",
                        score, floor)
            return False
        return True
    except Exception as e:  # noqa: BLE001
        log.warning("[kb] 向量库探活失败(按『库不可用』处理): %s", e)
        return False


def ensure_indexed_on_startup() -> None:
    """启动自愈:向量库探不到内容而 MySQL 里还有文档时,自动重建索引。

    失败只告警:自愈绝不能拖住服务启动,更不能让客服不可用。
    """
    try:
        docs = count_docs()
        if docs == 0:
            log.info("[kb] MySQL 里没有知识文档,跳过向量索引自愈")
            return
        if vector_index_alive():
            log.info("[kb] 向量索引正常(MySQL %d 篇文档),无需重建", docs)
            return
        log.warning(
            "[kb] 向量库没有可用内容(探针未过线),而 MySQL 里有 %d 篇文档 → 自动重建向量索引。"
            "常见原因:Chroma 容器被重建、docker-compose.chroma.yml 的卷没挂在 /data、"
            "或 collection 的 ANN 索引与向量不同步", docs
        )
        rebuilt = reindex_from_db()
        log.info("[kb] 启动自愈完成:重建 %d 篇,知识问答已恢复", rebuilt)
    except Exception as e:  # noqa: BLE001
        log.error("[kb] 启动索引自愈失败(不影响服务可用,可在后台点「重建向量」): %s", e, exc_info=True)


# ---------------------------------------------------------------- 检索

def retrieve(question: str | None) -> list[RetrievedChunk]:
    """检索命中块(按相似度阈值过滤),未命中返回空列表。阈值取运行时配置,改完当轮生效。"""
    if not question or not question.strip():
        return []
    top_k = max(1, config.rag_top_k())
    min_score = config.rag_min_score()

    col = _connect()
    if col is None:
        return []
    try:
        res = col.query(
            # 缓存里存的是 tuple(可哈希、防误改);Chroma 只吃 list/ndarray,这里转一次
            query_embeddings=[list(embedding.embed_query_cached(question.strip()))],
            n_results=top_k,
            include=["documents", "metadatas", "distances"],
        )
    except Exception as e:  # noqa: BLE001
        log.warning("[kb] 检索失败 query=%s : %s", question.strip(), e)
        return []

    ids = _first(res, "ids")
    docs = _first(res, "documents")
    metas = _first(res, "metadatas")
    dists = _first(res, "distances")

    out: list[RetrievedChunk] = []
    for i, _id in enumerate(ids):
        distance = dists[i] if i < len(dists) else None
        score = (1.0 - float(distance)) if distance is not None else None
        # 与 Spring AI 同口径:score = 1 - distance,再按阈值过滤
        if score is not None and score < min_score:
            continue
        md = metas[i] if i < len(metas) and isinstance(metas[i], dict) else {}
        out.append(
            RetrievedChunk(
                content=_str(docs[i] if i < len(docs) else ""),
                title=_str(md.get("title")),
                source_type=_str(md.get("sourceType")),
                ref_id=_num(md.get("refId")),
                kb_doc_id=_str(md.get(META_KB_DOC_ID)),
                score=score,
            )
        )

    if not out:
        # 0 命中最常见的原因不是「知识库没这条」,而是向量库空了(容器重建丢卷)。
        # 打一条日志把排查方向钉死,别让人对着 prompt 猜半天。
        log.info("[kb] 检索 0 命中 query=%s (topK=%d threshold=%s);若持续如此请先确认向量库非空",
                 question.strip(), top_k, min_score)
    return out


def _first(res: dict | None, key: str) -> list:
    v = (res or {}).get(key) or []
    if not v:
        return []
    first = v[0]
    return first if isinstance(first, list) else []


# ---------------------------------------------------------------- FAQ 种子 & 商品同步

def seed_faq() -> int:
    """载入 FAQ 种子(按 "## 标题" 切文档),先清后写,可重复执行。"""
    try:
        md = FAQ_FILE.read_text(encoding="utf-8")
    except OSError as e:
        raise RuntimeError(f"读取 FAQ 种子失败: {FAQ_FILE}") from e

    remove_by_source(SOURCE_SEED)
    n = 0
    for title, body in _split_markdown_sections(md):
        if not body.strip():
            continue
        try:
            ingest(title, SOURCE_SEED, None, body)
            n += 1
        except Exception as e:  # noqa: BLE001
            log.warning("[kb] seed 单篇失败 title=%s : %s", title, e)
    log.info("[kb] seedFaq 完成, 文档数=%d", n)
    return n


def sync_products() -> int:
    """把商品全量同步为知识文档(替换式,可重复执行)。

    商品数据经商品微服务获取(阶段 1 是占位实现,阶段 2 换 Dubbo),不直连 product 表。
    """
    from app import rpc

    try:
        rows = rpc.all_on_shelf()
    except Exception as e:  # noqa: BLE001
        log.warning("[kb] syncProducts 商品服务调用失败,本次跳过(不清空旧文档): %s", e)
        return 0
    if not rows:
        log.warning("[kb] syncProducts 商品服务返回空列表,跳过同步")
        return 0

    remove_by_source(SOURCE_PRODUCT)
    n = 0
    for p in rows:
        name = p.get("productName")
        if not name:
            continue
        try:
            ingest(f"【商品】{name}", SOURCE_PRODUCT, p.get("id"), _build_product_content(p))
            n += 1
        except Exception as e:  # noqa: BLE001
            log.warning("[kb] 商品同步失败 productId=%s : %s", p.get("id"), e)
    log.info("[kb] syncProducts 完成, 商品数=%d", n)
    return n


def _build_product_content(p: dict) -> str:
    sb = [f"商品名称：{p.get('productName')}"]
    brand = p.get("brand")
    if brand and str(brand).strip():
        sb.append(f"品牌：{brand}")
    price_line = f"售价：{p.get('price')} 元"
    seckill = p.get("seckillPrice")
    try:
        if seckill is not None and float(seckill) > 0:
            price_line += f"；秒杀价：{seckill} 元"
    except (TypeError, ValueError):
        pass
    sb.append(price_line)
    desc = p.get("description")
    if desc and str(desc).strip():
        sb.append(f"商品介绍：{str(desc).strip()}")
    return "\n".join(sb) + "\n"


def _split_markdown_sections(md: str) -> list[tuple[str, str]]:
    """按 "## 标题" 一级小节切 markdown,返回 [(标题, 正文)]。"""
    out: list[tuple[str, str]] = []
    cur_title: str | None = None
    cur_body: list[str] = []
    for line in md.replace("\r\n", "\n").split("\n"):
        t = line.strip()
        if t.startswith("## "):
            if cur_title is not None:
                out.append((cur_title, "\n".join(cur_body).strip()))
            cur_title = t[3:].strip()
            cur_body = []
        elif cur_title is not None:
            cur_body.append(line)
    if cur_title is not None:
        out.append((cur_title, "\n".join(cur_body).strip()))
    return out


# ---------------------------------------------------------------- 管理端只读

def list_docs() -> list[dict]:
    rows = db.query_all(
        "SELECT id, title, source_type, ref_id, chunk_count, status, create_time "
        "FROM ai_knowledge_doc ORDER BY id DESC"
    )
    out = []
    for r in rows:
        ct = r.get("create_time")
        out.append(
            {
                "id": int(r["id"]),
                "title": r.get("title"),
                "sourceType": r.get("source_type"),
                "refId": int(r.get("ref_id") or 0),
                "chunkCount": int(r.get("chunk_count") or 0),
                "status": r.get("status"),
                "createTime": ct.strftime("%Y-%m-%d %H:%M:%S") if ct else None,
            }
        )
    return out


def stats() -> dict:
    rows = db.query_all(
        "SELECT source_type AS st, COUNT(*) AS n, COALESCE(SUM(chunk_count),0) AS chunks "
        "FROM ai_knowledge_doc GROUP BY source_type"
    )
    by_source = [
        {"sourceType": r.get("st"), "docs": int(r.get("n") or 0), "chunks": int(r.get("chunks") or 0)}
        for r in rows
    ]
    return {"docsBySource": by_source, "faqResource": "faq/seckill-faq.md"}


# ---------------------------------------------------------------- 工具方法

def _str(o: Any) -> str:
    return "" if o is None else str(o)


def _num(o: Any) -> int:
    if isinstance(o, bool):
        return int(o)
    if isinstance(o, (int, float)):
        return int(o)
    try:
        return int(str(o))
    except (TypeError, ValueError):
        return 0

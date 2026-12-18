"""FastAPI 应用入口:装配中间件、路由与启动自愈。

**端口必须与 Java 版一致(8900)**:网关 `/robot/**` → `http://127.0.0.1:8900`,
vite `/robot` → 8025,两处都不用改。Java 版与 Python 版因此**不同时启动**。

启动顺序(对应 Java 版 SettingService @PostConstruct + KbService ApplicationReadyEvent):
1. 建 ai_setting 表并全量载入缓存(失败则全部回落默认值,不拦启动);
2. 补 ai_session/ai_message 的记忆用列(幂等,失败降级为「只有近期对话」);
3. 预热 ONNX embedding(第一次提问不必等模型加载);
4. 后台线程做向量索引自愈(MySQL 有文档而向量库空的自动重建)—— 绝不拖住启动。
"""

from __future__ import annotations

import asyncio
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from app import config, db, embedding, kb, schemas, session, tokens
from app.middleware import ChatGuardMiddleware, SecurityHeadersMiddleware
from app.routers import adminkey, chat, knowledge, settings

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)-5s [%(name)s] %(message)s",
    datefmt="%Y-%m-%d %H:%M:%S",
)
log = logging.getLogger("robot")


@asynccontextmanager
async def lifespan(app: FastAPI):
    log.info("智能客服(Python/FastAPI)启动中…端口=%d", config.SERVER_PORT)

    try:
        db.init_setting_table()
        db.reload_settings()
        log.info("[setting] 运行时配置已加载 %d 条:%s",
                 len(db.all_settings()), sorted(db.all_settings().keys()))
    except Exception:  # noqa: BLE001 —— 配置层坏掉不该拖垮整个客服
        log.error("[setting] 配置初始化失败,本次全部回落默认值", exc_info=True)

    session.migrate()

    # 预热:一次前向很便宜,省掉第一个用户的首字延迟;失败只告警
    await asyncio.to_thread(embedding.warmup)
    # tiktoken 首次取编码器会尝试联网下载(失败要等几秒),代价必须在启动时付掉:
    # 落在请求里是首字延迟,落在 /robot/health 里就是探活超时
    await asyncio.to_thread(tokens.warmup)

    # 索引自愈放到后台:全量重建要嵌一大堆块,绝不能拖住启动
    heal = asyncio.create_task(asyncio.to_thread(kb.ensure_indexed_on_startup))

    log.info("启动完成。网关入口:http://localhost:8025/robot/**(直连 http://127.0.0.1:%d)",
             config.SERVER_PORT)
    try:
        yield
    finally:
        if not heal.done():
            heal.cancel()
        session.shutdown()
        log.info("智能客服已停止")


app = FastAPI(
    title="智能客服(Python)",
    description="mall-seckill 智能客服的 Python 实现:LangChain agent + FastAPI SSE 流式 + RAG",
    version="1.0.0",
    lifespan=lifespan,
)

# 中间件顺序:**后添加的在外层**。SecurityHeaders 要在最外层,
# 这样守卫产生的 400/413/429 也带安全头(与 Java 版两个 Filter 的次序一致)。
app.add_middleware(ChatGuardMiddleware)
app.add_middleware(SecurityHeadersMiddleware)

app.include_router(chat.router)
app.include_router(knowledge.router)
app.include_router(settings.router)
app.include_router(adminkey.router)


@app.exception_handler(Exception)
async def unhandled(request: Request, exc: Exception) -> JSONResponse:
    """兜底:未预期的异常也回统一 Result 形状,而不是 FastAPI 的默认纯文本 500。"""
    log.error("[http] 未处理异常 %s %s : %s", request.method, request.url.path, exc, exc_info=True)
    return JSONResponse(status_code=500, content=schemas.error("服务器内部错误,请稍后再试。"))


@app.get("/robot/health")
async def health() -> dict:
    """探活(Java 版没有这个接口,新增的一个不冲突的只读端点)。"""
    return schemas.ok({
        "status": "up",
        "port": config.SERVER_PORT,
        "tokensPrecise": tokens.precise(),
    })


if __name__ == "__main__":
    import uvicorn

    uvicorn.run("app.main:app", host="0.0.0.0", port=config.SERVER_PORT, log_level="info")

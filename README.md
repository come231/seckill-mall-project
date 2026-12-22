# 秒杀系统技术报告

## 一、项目概述

本项目是一个基于微服务架构的分布式秒杀电商平台，采用前后端分离设计，后端使用 Spring Cloud 微服务技术栈，前端采用 Vue 3 + Element Plus 构建。

除秒杀主业务外，项目另以**独立应用**形态新增 **AI 智能客服**（ai-customer-service，端口 8900）：以商城右下角悬浮球为入口，提供基于 RAG 的知识问答、基于 Function Calling 的实时订单/商品查询、多轮会话记忆与转人工能力，为系统补齐可沉淀、可持续演进的智能问答闭环。

---

## 二、技术架构图

```
┌─────────────────────────────────────────────────────────────────┐
│                         前端 (Vue 3)                            │
│    Element Plus + Vue Router + Pinia + Axios + Vite             │
└─────────────────────────────────┬───────────────────────────────┘
                                  │ HTTP/Gateway
┌─────────────────────────────────▼───────────────────────────────┐
│                      API 网关 (Gateway)                          │
│         Spring Cloud Gateway + Sentinel + JWT                   │
└─────────────────────────────────┬───────────────────────────────┘
                                  │
        ┌───────────┬─────────────┼─────────────┬───────────┐
        ▼           ▼             ▼             ▼           ▼
   ┌─────────┐ ┌─────────┐ ┌─────────┐ ┌─────────┐ ┌─────────┐
   │ 用户服务 │ │商品服务  │ │ 订单服务 │ │ 库存服务 │ │通知服务  │
   └─────────┘ └─────────┘ └─────────┘ └─────────┘ └─────────┘
        │           │             │             │           │
        └───────────┴─────────────┼─────────────┴───────────┘
                                  │
                    ┌─────────────┼─────────────┐
                    ▼             ▼             ▼
               ┌────────┐    ┌────────┐   ┌────────┐
               │ MySQL  │    │ Redis  │   │RocketMQ│
               └────────┘    └────────┘   └────────┘
```

> **智能客服（AI）为旁路独立应用**：不注册 Nacos、不经过主网关，与秒杀主链路完全解耦，仅通过「直连 MySQL + 前端代理 HTTP/SSE」与商城互通，故上图未将其并入主链路。其内部架构如下。

```
┌───────────────────────────── seckill-vue（Vue3 + Element Plus 前端）─────────────────────────────┐
│  商城端：RobotWidget 悬浮球（SSE 打字机 / 转人工横幅）                                             │
│  管理端：「智能客服 → 知识库」页（统计/录入/删除/FAQ种子/同步商品/超管密钥轮换）                      │
│  vite 代理：/robot ────────────────────────────────► ai-customer-service(8900)                  │
└──────────────────────────────────────────────────────────────────────────────────────────────────┘
                            │ POST /robot/chat/stream(SSE) · /robot/chat · /robot/knowledge/*(X-Admin-Key)
                            ▼
┌───────────────── ai-customer-service（独立工程：Java21 + SpringBoot3.5 + Spring AI 1.1.8）────────────────┐
│  RobotChatController ── ChatClient ── DeepSeek（OpenAI 兼容协议）────────────────────► LLM            │
│        │ 单通道 SSE 流：ToolCallAdvisor 在流内自动执行工具并继续吐词                                  │
│        ├─ RAG：VectorStore(Chroma @8002) ◄─ 本地 ONNX Embedding(bge-small-zh)                       │
│        ├─ @Tool：查订单 / 查商品 / 转人工 → JdbcTemplate 只读老库                                    │
│        └─ 多轮记忆（窗口 window=8）+ ai_session / ai_message 落库                                  │
└──────────────────────────────────────┬──────────────────────────────────────────────────────────────┘
                                       ▼ 直连 MySQL seckill_cloud
        业务表（只读）：order / order_item / product        客服自持表：ai_session / ai_message
                                                          ai_knowledge_doc / ai_admin_key
                                                          另依赖 Chroma @8002（向量库）
```

---

## 三、后端技术栈

### 3.1 核心框架

| 技术 | 版本 | 说明 |
|------|------|------|
| Java | 11 | 开发语言 |
| Spring Boot | 2.7.18 | 基础框架 |
| Spring Cloud | 2021.0.5 | 微服务框架 |
| Spring Cloud Alibaba | 2021.0.5.0 | 阿里组件集成 |

### 3.2 服务治理

| 技术 | 说明 |
|------|------|
| **Nacos** | 服务注册与发现、配置中心 |
| **Spring Cloud Gateway** | API 网关，统一请求入口 |
| **OpenFeign** | 声明式 HTTP 客户端，用于服务间调用 |
| **Spring Cloud LoadBalancer** | 客户端负载均衡 |
| **Sentinel** | 流量控制、熔断降级 |

### 3.3 数据存储

| 技术 | 版本 | 说明 |
|------|------|------|
| MySQL | 8.0.33 | 关系型数据库，持久化业务数据 |
| MyBatis-Plus | 3.5.3.1 | ORM 框架，简化数据库操作 |
| Redis / Redisson | 3.17.6 | 分布式缓存、分布式锁 |

### 3.4 消息队列

| 技术 | 版本 | 说明 |
|------|------|------|
| RocketMQ | 2.2.3 | 异步消息处理，订单与库存的最终一致性 |

### 3.5 安全认证

| 技术 | 版本 | 说明 |
|------|------|------|
| JWT (jjwt) | 0.11.5 | 无状态认证_token 生成与验证 |

### 3.6 工具类

| 技术 | 版本 | 说明 |
|------|------|------|
| Lombok | 1.18.30 | 简化代码，消除冗余 getter/setter |

### 3.7 智能客服（AI）独立技术栈

> 下表为 **ai-customer-service**（独立工程）的技术栈。因 Spring AI 要求 Boot3.x / Java17+，与主微服务（Boot2.7 / Java11）运行环境硬冲突，故客服应用单独成工程、不并入父 pom，仅通过数据库直连与前端 HTTP 与主系统集成。

| 技术 | 版本 | 说明 |
|------|------|------|
| Java / Spring Boot | 21 / 3.5.15 | 客服独立工程运行时 |
| Spring AI | 1.1.8 | AI 抽象：ChatModel / EmbeddingModel / VectorStore / Function Calling / 流式 |
| LLM | DeepSeek（deepseek-chat） | OpenAI 兼容协议接入（base-url=api.deepseek.com），低成本、国内直连 |
| Embedding | bge-small-zh（本地 ONNX，512 维） | DeepSeek 不提供向量化，RAG 向量本地化；失败自动回退 all-MiniLM-L6-v2 |
| 向量库 | Chroma 1.0.0 @8002 | 专用容器 mall-ai-chroma（v2 API），collection=ai_knowledge |
| 实时通信 | SSE（SseEmitter） | 客服打字机流式；断连/超时自动取消上游，避免异常刷屏 |
| 前端 | 复用 Vue3 / Element Plus | RobotWidget 悬浮球 + 知识库管理页 |

---

## 四、前端技术栈

| 技术 | 版本 | 说明 |
|------|------|------|
| Vue | 3.5.30 | 渐进式前端框架 |
| Vite | 8.0.0 | 下一代前端构建工具 |
| Element Plus | 2.13.5 | 基于 Vue 3 的 UI 组件库 |
| Vue Router | 4.6.4 | 路由管理器 |
| Pinia | 3.0.4 | 状态管理（Vuex 替代品）|
| Axios | 1.13.6 | HTTP 客户端 |
| Sass | 16.0.7 | CSS 预处理器 |

---

## 五、各模块技术详情

### 5.1 seckill-gateway（网关服务）

**端口**：8080

**技术选型**：
- Spring Cloud Gateway - 请求路由、负载均衡
- Spring Cloud Sentinel Gateway - 限流降级
- JWT - Token 验证
- Redis Reactive - 网关层缓存

**核心功能**：
- JWT 认证拦截
- 请求路由转发
- 限流熔断
- 统一鉴权

---

### 5.2 seckill-common（公共模块）

**技术选型**：
- MyBatis-Plus - ORM 框架
- RocketMQ Spring Boot Starter - 消息发送
- MySQL Connector - 数据库驱动
- JWT - 令牌生成与解析
- Redisson - 分布式锁

**核心内容**：
- 公共实体类（BaseEntity）
- 统一响应结果（Result）
- 全局异常处理（GlobalExceptionHandler）
- 通用工具类（IdUtil）
- Redis 常量定义（RedisConstant）
- DTO 传输对象

---

### 5.3 seckill-user（用户服务）

**端口**：8081

**技术选型**：
- Spring Boot Web
- 依赖 seckill-common

**核心功能**：
- 用户注册
- 用户登录（JWT 认证）
- 用户信息管理

---

### 5.4 seckill-product（商品服务）

**端口**：8082

**技术选型**：
- Spring Boot Web
- MyBatis-Plus
- OpenFeign（供其他服务调用）

**核心功能**：
- 商品列表查询
- 商品详情查询
- 秒杀商品信息

---

### 5.5 seckill-stock（库存服务）

**端口**：8083

**技术选型**：
- Spring Boot Web
- MyBatis-Plus
- RocketMQ Consumer - 监听库存扣减消息
- Redisson - 分布式锁

**核心功能**：
- 库存查询
- 库存扣减（通过 MQ 异步处理）
- 库存不足时取消订单

---

### 5.6 seckill-order（订单服务）

**端口**：8084

**技术选型**：
- Spring Boot Web
- MyBatis-Plus
- RocketMQ Producer - 发送库存扣减消息

**核心功能**：
- 创建订单（先创建订单，再异步扣减库存）
- 订单查询
- 订单状态轮询
- 取消订单（库存不足时）

---

### 5.7 seckill-notice（通知服务）

**端口**：8085

**技术选型**：
- Spring Boot Web
- MyBatis-Plus
- Redis - 未读消息计数缓存

**核心功能**：
- 系统通知管理
- 个人消息通知
- 未读消息计数
- 消息已读/全部已读

---

### 5.8 seckill-Vue（前端）

**端口**：5173（开发环境）

**技术选型**：
- Vue 3 + Composition API
- Vite 构建
- Element Plus 组件库
- Pinia 状态管理
- Axios 请求封装

**核心页面**：
- 登录/注册页
- 商品列表页
- 商品详情页（秒杀抢购）
- 购物车页
- 消息通知页
- 智能客服悬浮球（RobotWidget：SSE 流式对话 / 转人工）
- 客服知识库管理页（admin：知识录入/删除、FAQ 种子、商品同步、管理密钥轮换）

---

### 5.9 ai-customer-service（智能客服服务）

**端口**：8900（独立工程：不并入微服务父 pom、不注册 Nacos，旁路挂载于商城前端）

**定位**：以独立应用形态新增的 **AI 智能客服**，悬浮球入口打通「知识问答 → 业务查询 → 会话记忆 → 转人工」客服闭环。

**技术选型**：
- Java 21 + Spring Boot 3.5 + Spring AI 1.1.8
- DeepSeek（OpenAI 兼容协议）· 本地 ONNX Embedding（bge-small-zh）
- Chroma 向量库（collection=ai_knowledge）· MySQL seckill_cloud 直连复用
- SSE 流式（SseEmitter）· Function Calling（@Tool 回调）

**核心能力**：
- **知识问答（RAG）**：后台手工录入 / FAQ 种子 / 一键同步商品表 → 切块（约 260 字 ± 40 重叠）向量化入 Chroma；用户提问先检索 TopK=3、相似度阈值 0.6，命中资料后让模型**仅依据资料**作答，防止编造
- **业务实时查询**：模型按需自动调用本地工具，直连只读老表（order / product）返回**真实**订单状态、商品价格库存；不写库、不加事务，不影响秒杀主链路
- **多轮会话记忆**：按 sessionId 保留最近 8 条消息窗口并注入上下文，消息落 ai_message，重启后续聊、可复盘
- **转人工**：用户或模型触发 → 会话标记 `transferred` 并记录原因，引导留手机号/订单号
- **管理鉴权**：超管引导钥（X-Master-Key）轮换共享钥；知识接口以 X-Admin-Key 校验，密钥库中仅存 sha256 哈希

**主要接口**：
- `/robot/chat`：对话、`/stream`（SSE：hello→token×N→done）、`/session`、`/transfer`、`/history`
- `/robot/knowledge`：list / stats / manual / seed / sync/product / delete
- `/robot/admin-key`：generate / status

---

## 六、核心业务流程

### 6.1 秒杀抢购流程

```
1. 用户点击抢购 → 前端发送请求到网关
2. 网关鉴权 → 路由到订单服务
3. 订单服务创建订单（待支付状态）→ 发送 RocketMQ 消息
4. 库存服务消费消息 → 扣减库存
   ├─ 库存充足：更新订单状态为已支付
   └─ 库存不足：取消订单，回滚库存
5. 前端轮询订单状态 → 显示抢购结果
```

### 6.2 消息通知流程

```
1. 系统/用户发送通知 → 写入通知表 + Redis 未读计数
2. 用户访问通知页 → 查询未读计数
3. 用户点击消息 → 标记已读 + 减少 Redis 计数
4. 用户点击全部已读 → 批量标记已读
```

### 6.3 智能客服问答流程（AI）

```
1. 商城用户点开悬浮球 → 前端绑定并持久化 sessionId（localStorage）
2. 用户提问 → POST /robot/chat/stream（SSE 流式）
   ├─ 后端取最近 8 条历史（ai_message 落库记忆）拼【最近对话】
   ├─ 知识库检索当前问题（向量化 → Chroma TopK=3）命中拼【参考资料】
   └─ 系统提示 + 问题 交给 LLM（DeepSeek）；模型需要真实数据时自动调用工具
3. 工具执行：查订单 / 查商品（只读老库）→ 结果回填模型 → 继续吐词（SSE 单通道）
4. 前端逐 token 渲染（打字机）→ done 事件将整段 assistant 消息落库
5. 用户表达"转人工/投诉" → 模型自动调 transferToHuman → ai_session 标记 transferred
6. 管理员在后台：手工录入知识 / 一键同步商品（增量热更新，立即可问）/ 轮换管理密钥
```

---

## 七、数据库表

| 表名 | 说明 |
|------|------|
| user | 用户表 |
| product | 商品表 |
| stock | 库存表 |
| order_info | 订单表 |
| notice | 系统通知表 |
| user_notice | 个人消息表 |
| ai_session | 客服会话表（智能客服新增） |
| ai_message | 客服消息留痕表（智能客服新增） |
| ai_knowledge_doc | 客服知识库文档源表（智能客服新增，MySQL 侧源文档，向量存 Chroma） |
| ai_admin_key | 客服管理密钥表（智能客服新增，仅存 sha256） |

---

## 八、真实压测与一致性验证

> 完整脚本、对账 SQL 与分档明细见 [`test/压测与限流实测记录.md`](test/压测与限流实测记录.md)。以下数据均来自本机真实运行（2026-12-21），已完成 JIT 与连接池预热。

- **① 机器与容器配置**：AMD Ryzen 7 7840H（8C16T）/ 16 GB RAM，Windows 11 + Docker Desktop（WSL2 分配 16 vCPU / 7.36 GiB 内存），压测端与被测服务同机部署；核心服务 `mall-order` / `mall-stock` / `mall-product` 各限 **640 MiB**，`mall-gateway` / `mall-user` 各限 **512 MiB**，`mall-redis` 限 **256 MiB**（同机共跑 MySQL 8.0、Nacos 3.2.4、RocketMQ 5.2.0）。
- **② 并发模型与持续时间**：
  - **k6 分档秒杀**：50 / 100 / 200 / 500 VU（1 VU = 1 独立用户 Token），每档 15s，每档独立复位 500 件库存；
  - **JMeter 持续满载**：大库存不售罄场景，持续约 100s，累计 **30,524** 笔真实完整下单。
- **③ 核心吞吐与分位延迟**：

| 压测场景 | 并发 / 样本量 | 吞吐 (QPS / TPS) | 错误率 | avg (ms) | P90 (ms) | P95 (ms) | P99 (ms) |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **k6 50 VU 秒杀** | 50 独立用户 / 3,008 req | **196.12 QPS** | **0.00%** | 249.74 | 542.96 | **704.41** | **1,853.38** |
| **k6 100 VU 秒杀（甜点档）** | 100 独立用户 / 4,891 req | **296.82 QPS** | **0.00%** | 307.13 | 527.35 | **695.47** | **2,246.31** |
| **k6 500 VU 瞬时售罄** | 500 独立用户 / 3,804 req | **217.70 QPS** | **0.00%** | 2,034.74 | 3,154.01 | **9,470.17** | **15,178.28** |
| **JMeter 持续满载下单** | 持续 ~100s / 30,524 单 | **304.5 TPS** | **0.00%** | 602 | 904 | **1,243** | **2,944** |

- **④ 正确性校验（超卖 = 0）**：
  - **500 并发抢 500 件**：`Redis 剩余库存 (0) == MySQL 剩余库存 (0)`，`MySQL 扣减库存 (500) == 有效订单数 (500) == 订单明细件数 (500)`，**超卖 = 0**；
  - **JMeter 30,525 笔连续下单**（1 冒烟 + 30,524 压测）：`Redis 扣减 (30,525) == MySQL 扣减 (30,525) == 成功下单数 (30,525)`，**误差 = 0，超卖 = 0**；
  - **单用户令牌桶限流验证**（`qps-limit=5`，10 VU / 5s）：1,185 次请求精准放行 25 次、拦截 1,160 次（拦截率 97.9%，0 异常）。

---

## 九、快速启动指南

### 9.1 环境准备
- **基础中间件**：MySQL 8.0（建库 `seckill_cloud`）、Nacos（注册/配置中心）、RocketMQ（NameServer + Broker）、Docker Desktop（用于一键运行微服务与 Redis / Chroma）。
- **密钥配置（严禁提交到 Git）**：
  - 复制根目录 `.env.example` 为 `.env`，按本机环境填写数据库与中间件地址；
  - 如需启用 AI 智能客服，在 `ai-customer-service/local-keys.properties`（Spring AI 版）或 `ai-customer-service-py/local-keys.properties`（Python LangChain 版）中配置 `deepseek.api-key=<你的密钥>`（两文件均已加入 `.gitignore`）。

### 9.2 Docker Compose 一键启动核心微服务
```bash
# 仅启动核心秒杀链路（低内存模式：Redis + 网关 + 用户/商品/订单/库存 + Nginx 前端）
docker compose up -d redis gateway user product order stock nginx

# 按需补充购物车、通知或限流监控面板
docker compose up -d cart notice sentinel-dashboard
```
启动后默认访问入口：
- 商城前端（Nginx 反代）：`http://localhost:8088`
- API 网关直连：`http://127.0.0.1:8025`（用户 `8110` / 商品 `8030` / 库存 `8040` / 订单 `8060` / Redis `6380`）

### 9.3 启动 AI 智能客服（支持一键切换后端）
```bash
# 1. 启动向量库 Chroma（端口 8002）
docker compose -f ai-customer-service/docker-compose.chroma.yml up -d

# 2. 启动 Spring AI 版客服（Java 21，端口 8900）
cd ai-customer-service && mvn spring-boot:run
# 或启动 Python LangChain 版客服（端口 8901）
# cd ai-customer-service-py && uvicorn app.main:app --port 8901
```
- 前端开发环境可在 `seckill-vue/.env.development` 中通过 `VITE_ROBOT_BACKEND=spring-ai | langchain` 一键切换客服后端。

---

## 十、总结

本项目采用了成熟的微服务架构方案，具有以下特点：

1. **高可用**：多服务独立部署，单点故障不影响整体
2. **高并发**：Redis Lua 原子预扣 + 令牌桶限流 + RocketMQ 事务消息异步削峰，压测验证零超卖
3. **可扩展**：Nacos 注册发现，便于服务水平扩展
4. **可演进**：以独立应用外挂 AI 智能客服（支持 Spring AI / LangChain 双后端切换），具备知识问答 / 业务查询 / 会话记忆 / 转人工完整闭环，与主链路解耦
5. **前后端分离**：Vue 3 + Spring Cloud，职责清晰
6. **安全性**：JWT 无状态认证、网关统一鉴权，密钥文件本地隔离不入库

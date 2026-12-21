# mall-seckill 智能客服演进与 AI 量化评测接入方案（规划稿）

> **文档状态**：暂存规划（**当前阶段不实施**）。待独立的 **AI 量化评测平台** 开发完成，且通用智能客服框架（`cs-framework`）核心能力成熟后，按本文档约定的接口契约平滑接入。

---

## 一、背景与演进目标

### 1. 当前现状
- **`mall-seckill`（电商宿主）**：已完成 Spring Cloud + Dubbo + RocketMQ 秒杀核心链路，内置 Java 21 Spring AI（`8900`）与 Python LangChain（`8901`）两套基础客服，并通过配置支持一键切换。
- **`cs-framework`（独立智能客服框架）**：具备 LangGraph 状态机、混合检索（BM25 + Milvus/Qdrant + Rerank）、真转人工 `interrupt/resume`、9 个可插拔扩展点与 3D Web Component 前端组件，但尚未接入真实高并发电商业务。
- **`ai-eval-platform`（规划中的独立项目）**：专门用于知识库问答与 Agent 效果的量化评测、A/B 实验对比与收益分析。

### 2. 演进目标
1. **能力升级**：将 `mall-seckill` 的客服能力平滑接入成熟后的 `cs-framework`，在不污染框架核心的前提下落地真实电商场景。
2. **数据驱动优化**：通过 `ai-eval-platform` 对 `Spring AI 基线` 与 `cs-framework（混合检索 + Rerank + 阈值标定）` 进行同数据集量化对比，用真实指标证明 AI 收益并指导针对性调优。

---

## 二、三大项目的职责边界

| 项目 | 定位 | 职责范围 | 禁止事项 |
| :--- | :--- | :--- | :--- |
| **`mall-seckill`** | 电商业务宿主 | 提供商品/订单/库存只读 `internal` 接口、用户 JWT 身份体系、FAQ/商品知识源、前端悬浮球挂载与网关 `/robot/**` 路由 | 不在商城业务服务中耦合复杂 RAG/Agent 编排逻辑 |
| **`cs-framework`** | 通用可插拔智能客服引擎 | LangGraph 对话编排、混合检索与 Rerank、低置信拒答、转人工挂起/恢复、统一 SSE 输出；通过独立 `mall_adapter` 扩展包对接商城 | 不把 `mall-seckill` 表结构或业务代码硬编码进核心层（保持架构分层门禁） |
| **`ai-eval-platform`** | 独立 AI 量化评测平台 | 评测集管理、多 Target 自动化跑测、4 维指标计算（规则 + LLM-as-a-Judge）、A/B 实验对比、BadCase 归因与 ROI 看板 | 不直接操作业务库，仅通过统一 HTTP/SSE 协议调用被测客服 |

---

## 三、正式接入的前置条件（准入门槛）

满足以下条件后再启动接入实施：

### 1. `cs-framework` 成熟度要求
- [ ] 低置信拒答（`min_score`）与混合检索/Rerank 链路完整跑通；
- [ ] 会话与检查点持久化支持 DB/SQLite（摆脱纯进程内存 `inproc` 限制）；
- [ ] 工具调用（Tool Calling）与鉴权上下文透传扩展点稳定；
- [ ] 前端悬浮球/Web Component 形态稳定（3D 资产减面压缩或支持轻量 2D 降级）。

### 2. `ai-eval-platform` 成熟度要求
- [ ] 支持 JSONL 黄金评测集导入与版本管理；
- [ ] 支持可插拔 Target Adapter（至少支持标准 HTTP/SSE 对话接口跑测）；
- [ ] 具备检索质量 + 生成质量 + 结局准确性 + 性能成本 4 维自动评分能力；
- [ ] 具备两次评测任务（`EvalRun`）的对比视图与 BadCase 诊断明细。

---

## 四、核心对接契约（提前约定，避免后期返工）

> 未来分别开发 `cs-framework` 和 `ai-eval-platform` 时，遵循以下契约即可做到接入时**零大改**。

### 1. 商城 → 客服引擎（`mall_adapter` 消费的只读接口）
`mall-seckill` 现有只读端点保持稳定，供 `cs-framework` 的 `mall_adapter` 封装为业务 Tool：

| 服务 | 接口 | 用途 |
| :--- | :--- | :--- |
| `seckill-order` (`8060`) | `GET /order/internal/detail/by-order-no` | 按订单号查单（带 `userId` 归属校验） |
| `seckill-order` (`8060`) | `GET /order/internal/list` | 按当前登录用户检索订单（关键词/日期/状态） |
| `seckill-product` (`8030`) | `GET /product/internal/search` | 按关键词搜索在售商品 |
| `seckill-product` (`8030`) | `GET /product/internal/recommend` | 按关键词与预算区间推荐在售商品 |
| `seckill-product` (`8030`) | `GET /product/internal/all` | 全量在售商品（用于知识库定时/手动同步） |
| `seckill-stock` (`8040`) | `GET /stock/internal/{productId}` | 查询商品实时可用库存 |

**身份安全约定**：
- 前端请求 `/robot/**` 时携带 `Authorization: Bearer <mall_jwt>`；
- `mall_adapter` 验签提取 `userId` 存入请求上下文（`ContextVar`），**严禁将 `userId` 作为大模型 Tool 入参**，杜绝越权查单。

### 2. 前端/网关 → 客服引擎（一键切换入口）
沿用已搭建的一键切换机制：
- 本地开发：[seckill-vue/.env.development](file:///d:/DesktopFiles/作品集项目/mall-seckill/seckill-vue/.env.development) 扩展 `VITE_ROBOT_BACKEND=cs-framework`（指向 `http://localhost:8123`）；
- 网关/Nginx：通过 `ROBOT_BACKEND_URL` 环境变量切换 `8900`（Spring AI）/ `8901`（LangChain）/ `8123`（cs-framework）。

### 3. 客服引擎 → AI 量化评测平台（评测观测契约）
为方便 `ai-eval-platform` 无侵入量化评测，建议 `cs-framework` 与对照客服在非流式评测接口或 SSE `done` 帧中统一返回以下观测字段：

```json
{
  "sessionId": "S-eval-001",
  "answer": "最终回答文本",
  "stage": "answered",
  "refuseReason": null,
  "citations": [
    { "docId": "seckill-faq.md#0", "score": 0.84, "snippet": "..." }
  ],
  "toolCalls": [
    { "name": "recommendProducts", "args": { "keyword": "耳机", "maxPrice": 500 }, "ok": true }
  ],
  "metrics": {
    "ttftMs": 420,
    "totalMs": 1680,
    "promptTokens": 920,
    "completionTokens": 185
  }
}
```

---

## 五、AI 量化评测指标与收益分析体系

### 1. 评测集分层设计（建议 60–100 条起步）
- **政策/FAQ 知识问答（30%）**：秒杀规则、超时取消、退换货、发货时效；
- **商品咨询与推荐（25%）**：多条件预算/品类推荐、库存状态查询；
- **个人订单查询（15%）**：匿名态引导登录、登录态查单、防越权校验；
- **边界与拒答题（20%）**：知识库外问题、诱导编造、Prompt 注入攻击；
- **转人工场景（10%）**：明确要求人工客服、复杂售后投诉。

### 2. 四维量化指标
| 维度 | 核心指标 | 计算方式 |
| :--- | :--- | :--- |
| **检索质量（RAG）** | `Hit@K`、`Recall@K`、`MRR` | 比对返回 `citations` 与标注标准文档 ID |
| **生成质量** | `Faithfulness`（忠实度/反幻觉）、`Answer Relevance`、`Must-Include` 事实命中率 | 规则断言 + LLM-as-a-Judge（1–5 分制） |
| **业务结局准确性** | `Answer / Refuse / Handoff` 路由准确率、Tool 名称与参数准确率 | 比对 `stage` / `toolCalls` 与期望标签 |
| **性能与业务 ROI** | `TTFT` 首字延迟、`P95` 总耗时、单千次问答成本（¥）、**自助解决率** | 真实耗时打点 + Token 定价换算 |

### 3. 核心对照实验设计（用于量化优化收益）
保留 `mall-seckill` 现有 Spring AI 服务作为 **Baseline**，在评测平台中建立 3 组标准对照实验：
1. **Baseline（`v1_spring_ai_chroma`）**：纯向量检索 + 默认阈值；
2. **Experiment A（`v2_cs_hybrid`）**：`cs-framework` 开启 BM25 + Milvus 混合检索；
3. **Experiment B（`v3_cs_hybrid_rerank_calibrated`）**：开启 Rerank + 经阈值扫描标定后的最优 `min_score`。

通过 3 组对比，直接产出可复现的量化结论（如 Recall@3 提升幅度、幻觉/误答率下降幅度、拒答准确率提升幅度、自助解决率提升与单次成本变化）。

---

## 六、未来实施路线（成熟后执行）

1. **阶段一：业务适配器接入（2–3 天）**
   - 在 `cs-framework` 新增 `mall_adapter`（JWT 验签 + 订单/商品/库存 Tool + 商品/FAQ 知识同步）；
   - 在 `seckill-vue` / 网关中增加 `cs-framework` 切换选项，完成端到端回归。
2. **阶段二：评测平台对接与基线跑测（2 天）**
   - 导入 `mall-seckill` 真实业务黄金评测集；
   - 跑通 `Spring AI` 与 `cs-framework` 双 Target 评测并落库基线数据。
3. **阶段三：BadCase 归因与针对性调优（2–3 天）**
   - 基于评测看板定位检索漏召回、误拒答、幻觉与工具参数错误；
   - 通过调整分块策略、Rerank 权重、标定 `min_score` 阈值与优化 Prompt 完成迭代复测，沉淀最终量化报告写入项目文档与简历。

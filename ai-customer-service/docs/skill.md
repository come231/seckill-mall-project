1. **Agent 控制层（RobotChatController）**：接收用户流式对话，管理 session 上下文
2. **LLM 决策层（DeepSeek）**：依靠 System Prompt + Skill 描述，输出工具调用指令（function name + arguments）
3. **Skill 调度引擎（SkillRegistry / SkillExecutor）**：注册所有技能，根据函数名路由执行对应 Skill
4. **Skill 实现层**：每一个业务能力独立实现，统一接口规范
5. **外部业务服务层**：调用商城订单 / 物流 / 商品 / 售后 / 优惠券微服务
6. **结果回传层**：Skill 返回结构化数据，交给 LLM 润色成自然语言流式返回用户

>
> 分工：
> Prompt 负责**选哪个 Skill、填参数、话术美化**
> Skill 负责**真实调用业务接口、参数校验、异常捕获、返回结构化 JSON**

# 二、Skill 统一抽象定义（核心 Java 模型）

## 1. Skill 元数据（给大模型 Function‑Calling 的描述信息）

每一个 Skill 对外暴露一套固定 schema，用于告诉 LLM：什么时候调用、需要哪些参数

```
/**
 * Skill元信息，用于生成function calling json描述
 */
@Data
public class SkillMeta {
    // 技能唯一标识（function name）
    private String name;
    // 技能描述Prompt：告诉大模型这个技能是干嘛的
    private String description;
    // 参数JSON Schema
    private JsonSchema parameters;
    // 是否需要登录用户身份
    private boolean requireUserId;
    // 技能分类：订单/物流/商品/售后/营销/人工
}
```

## 2. Skill 统一执行接口（所有 Skill 实现这个接口）

```
/**
 * 所有Skill的顶层接口
 */
public interface BaseSkill {

    // 获取技能元数据（给LLM function calling使用）
    SkillMeta getMeta();

    /**
     * 执行技能
     * @param context 会话上下文：sessionId, userId, 对话摘要
     * @param params LLM填充的入参Map
     * @return 结构化执行结果（不要直接返回自然语言，返回业务JSON）
     */
    SkillResult execute(SkillContext context, Map<String, Object> params);
}
```

### 上下文对象 SkillContext

```
@Data
public class SkillContext {
    private String sessionId;
    private Long userId;
    // 会话记忆：上一轮查询的订单号、商品ID
    private Map<String, Object> sessionMemory;
}
```

### 返回结果 SkillResult（标准化）

```
@Data
public class SkillResult {
    // 业务数据，交给大模型整理话术
    private Object data;
    // 是否执行成功
    private boolean success;
    // 错误码、错误描述（网络异常/无权限/查不到订单）
    private String errorMsg;
    // 前端可展示操作按钮配置
    private List<String> actions;
}
```

# 三、Skill 注册与调度引擎设计

1. **SkillRegistry 技能注册中心**
   项目启动时自动扫描所有实现`BaseSkill`的 Bean，把全部`SkillMeta`收集起来，转换成 DeepSeek Function‑Calling 数组传给大模型。
2. **SkillExecutor 执行器**
   流程：
   1）LLM 返回调用指令 `name:query_order, params:{orderNo:"xxx"}`
   2）执行器从 Registry 找到对应的 Skill 实例
   3）填充上下文 userId、sessionMemory
   4）参数校验（必填字段是否缺失、格式校验）
   5）执行 Skill 逻辑，调用商城业务接口
   6）捕获异常，封装为统一 SkillResult
   7）把结果塞回对话消息列表，再次丢给 LLM 生成自然语言回答

>
> 关键点：**业务接口调用在 Java 后端执行，大模型只负责决策，不发起 HTTP 请求**

# 四、商城完整 Skill 分类设计（业务清单 + 入参 + 返回内容）

## 1. 订单类技能

### 1.1 queryOrderSkill 查询单个订单

- name: `query_order`
- description: 根据订单号查询订单详情，下单时间、状态、实付金额、商品列表
- params: orderNo（非必填，如果为空自动读取会话记忆）
- 依赖服务：订单微服务
- 返回：订单结构化 JSON

### 1.2 listUserOrderSkill 查询我的最近订单

- name: `list_user_order`
- description: 获取用户最近 5 条订单，用户不知道订单号时调用
- params: 无（从上下文拿 userId）

### 1.3 cancelOrderSkill 取消未支付订单

- name: `cancel_order`
- description: 取消待付款订单，只能取消未支付状态订单
- params: orderNo

## 2. 物流类技能

### 2.1 queryLogisticsSkill 查询物流轨迹

- name: `query_logistics`
- params: orderNo
- 返回：快递公司、运单号、时间节点、物流异常标记

### 2.2 remindDeliverySkill 催发货

- name: `remind_delivery`
- params: orderNo
- 能力：调用商城催单接口，生成催单记录

## 3. 商品导购类技能

### 3.1 queryProductSkill 查询商品详情库存价格

- name: `query_product`
- params: productName / productId
- 返回：售价、库存、规格、发货时效、是否包邮

### 3.2 searchSimilarProductSkill 相似商品推荐

- name: `search_similar_product`
- params: productId

## 4. 营销资产类技能

### 4.1 queryCouponSkill 查询我的优惠券

- name: `query_coupon`
- params: 无（userId）

### 4.2 queryPromotionSkill 查询活动规则

- name: `query_promotion`
- params: keyword（活动名称）

## 5. 售后工单类技能

### 5.1 applyRefundSkill 申请退款

- name: `apply_refund`
- params: orderNo, refundReason
- 前置校验：订单状态、售后期是否允许退款

### 5.2 queryAfterSaleSkill 查询售后进度

- name: `query_after_sale`
- params: orderNo

## 6. 知识库问答技能（RAG Skill）

### 6.3 searchKnowledgeSkill 规则检索

- name: `search_knowledge`
- description: 查询商城固定规则：7 天无理由、运费险、发货时效
- params: query

## 7. 人工转接兜底技能

### transferManualSkill 转人工客服

- name: `transfer_manual_service`
- params: sessionId
- 能力：调用客服系统接口，将会话分配人工坐席

# 五、单个 Skill 代码示例（查询物流）

```
@Component
public class QueryLogisticsSkill implements BaseSkill {

    // 注入商城物流Feign客户端
    @Autowired
    private LogisticsFeignClient logisticsFeignClient;

    @Override
    public SkillMeta getMeta() {
        SkillMeta meta = new SkillMeta();
        meta.setName("query_logistics");
        meta.setDescription("查询订单物流轨迹，用户询问物流到哪了、什么时候送达时调用");
        meta.setRequireUserId(true);
        // 配置参数schema：orderNo，字符串，必填
        return meta;
    }

    @Override
    public SkillResult execute(SkillContext context, Map<String, Object> params) {
        String orderNo = (String) params.get("orderNo");
        // 如果LLM没传订单号，尝试从会话记忆读取上一次的orderNo
        if(orderNo == null){
            orderNo = (String) context.getSessionMemory().get("lastOrderNo");
        }
        if(orderNo == null){
            return SkillResult.fail("缺少订单编号，请提供订单号");
        }
        try {
            LogisticsVO vo = logisticsFeignClient.getLogistics(orderNo);
            // 成功后写入会话记忆，下一轮对话不用重复输入订单号
            context.getSessionMemory().put("lastOrderNo",orderNo);
            return SkillResult.success(vo);
        }catch (Exception e){
            return SkillResult.fail("物流查询服务暂时异常");
        }
    }
}
```

# 六、Agent 完整执行时序（一次用户对话全流程）

1. 用户提问：我的订单物流什么时候到？
2. 系统拼接：SystemPrompt + 全部 SkillMeta 列表 + 历史对话消息，请求 DeepSeek
3. LLM 决策：调用 `query_logistics`，参数需要 orderNo
4. 如果缺少 orderNo → LLM 直接反问用户要订单号（不执行 Skill）
5. 用户提供订单号后，再次请求 LLM，生成完整工具调用
6. Java SkillExecutor 执行 QueryLogisticsSkill，调用商城物流接口
7. 返回结构化物流数据，追加到对话消息中
8. 再次请求 LLM，由 Prompt 约束把 JSON 整理成友好客服话术，流式返回前端

# 七、配套工程设计要点（生产可用）

1. **会话记忆持久化（Redis）**
   session 维度保存临时变量：lastOrderNo、lastProductId，减少用户重复输入参数
2. **Skill 权限拦截**
   校验当前 userId 是否属于该订单所有者，禁止查别人订单
3. **超时 & 熔断**
   Skill 调用商城接口增加 feign 超时、sentinel 熔断；接口失败返回友好业务结果，不抛出异常中断对话流
4. **重试策略放在 Agent 层面**
   网络抖动类异常（SSL 握手、连接重置）在 SkillExecutor 增加可重试标记
5. **埋点日志**
   记录每一轮对话：触发了哪个 Skill、入参、执行结果、是否成功、是否转人工，用于后续优化 Prompt 和业务流程
6. **版本管理**
   Skill 支持启用 / 禁用配置，商城大促期间临时关闭部分售后自动处理技能

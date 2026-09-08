package com.example.robot.controller;

import com.example.robot.common.Result;
import com.example.robot.config.RobotProperties;
import com.example.robot.service.KbService;
import com.example.robot.service.SessionContext;
import com.example.robot.service.SessionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 客服对话接口。
 * D1:基础问答 → D2:检索增强(RAG) → D3:工具调用(Function Calling)+ 多轮记忆(窗口,落库)+ 转人工。
 *
 * <p>每轮流程:
 * <ol>
 *   <li>解析/生成 sessionId,写入 SessionContext(供工具读取当前会话)</li>
 *   <li>取最近 N 条 ai_message → 组装「最近对话」上下文(重启后也能续上,因为落库)</li>
 *   <li>对当前问题做知识库检索,命中则附「参考资料」(仅依据资料答,不编造)</li>
 *   <li>系统提示 + 当前问题 → ChatClient(工具已由 ToolCallbackProvider 自动装配,
 *       模型决定查订单/查商品/转人工时由框架执行对应方法)</li>
 *   <li>把 user/assistant 各落一条到 ai_message</li>
 * </ol>
 * 响应契约保持 {code,msg,data},不破坏 D1/D2。</p>
 */
@RestController
@RequestMapping("/robot/chat")
public class RobotChatController {

    private static final Logger log = LoggerFactory.getLogger(RobotChatController.class);

    /** D3 策略提示:身份 + 能力(资料/工具/记忆)+ 铁律(不编造)。 */
    private static final String SYSTEM_PROMPT =
            "你是某电商商城(seckill)的智能客服助手,名叫「小M」,语气友好、简洁专业,使用中文回答。\n"
          + "你有以下能力:\n"
          + "1) 知识问答:当【参考资料】里有与问题相关的内容时,严格依据资料回答,不编造条款/价格。\n"
          + "2) 实时业务查询:用户报订单号、问订单进度或问商品价格库存时,应调用工具 queryOrderByOrderNo / "
          + "   queryProductByName 查询后再回答;工具查到什么就答什么,查不到要如实说,绝不编造订单状态。\n"
          + "3) 转人工:用户明确表达「转人工/找真人/投诉/不想和机器人说」等意图时,调用 transferToHuman 并把会话转人工。\n"
          + "4) 多轮对话:可参考【最近对话】理解上下文,指代不明时可追问,但不要臆造之前没说过的话。\n"
          + "铁律:资料与工具未覆盖的问题,先如实说明,再礼貌建议转人工(客服热线 400-800-8888),禁止瞎编。";

    private final ChatClient chatClient;
    private final KbService kbService;
    private final SessionService sessionService;
    private final SessionContext sessionContext;
    private final RobotProperties props;

    public RobotChatController(ChatClient.Builder builder, KbService kbService,
                               SessionService sessionService, SessionContext sessionContext,
                               RobotProperties props) {
        // 工具(Transfer etc.)已由容器中 ToolCallbackProvider 自动装配进 Builder
        this.chatClient = builder.build();
        this.kbService = kbService;
        this.sessionService = sessionService;
        this.sessionContext = sessionContext;
        this.props = props;
    }

    /** 新开一个会话,返回 sessionId(前端持该 id 参与多轮)。 */
    @PostMapping("/open")
    public Result<String> open() {
        return Result.ok(newSessionId());
    }

    /**
     * 对话。请求体: {"message":"...","sessionId":"(可选,多轮复用)"}
     */
    @PostMapping
    public Result<String> chat(@RequestBody(required = false) ChatReq req) {
        if (req == null || req.message() == null || req.message().isBlank()) {
            return Result.error("message 不能为空");
        }
        String sessionId = (req.sessionId() == null || req.sessionId().isBlank())
                ? newSessionId() : req.sessionId().trim();
        String message = req.message().trim();

        sessionContext.set(sessionId);
        try {
            sessionService.ensureSession(sessionId, "widget");
            sessionService.saveMessage(sessionId, "user", message);

            String answer = answer(sessionId, message);
            sessionService.saveMessage(sessionId, "assistant", answer);
            return Result.ok(answer);
        } catch (Exception e) {
            log.error("[chat] 对话失败 sessionId={} : {}", sessionId, e.toString(), e);
            return Result.error("抱歉,我刚刚开小差了,请稍后再试一次。");
        } finally {
            sessionContext.clear();
        }
    }

    /** 实际组 prompt 并调模型(带记忆/资料/工具)。 */
    private String answer(String sessionId, String message) {
        List<SessionService.Msg> history = sessionService.recent(sessionId, props.getMemory().getWindow());
        List<KbService.RetrievedChunk> hits = kbService.retrieve(message);

        StringBuilder system = new StringBuilder(SYSTEM_PROMPT);
        if (!history.isEmpty()) {
            system.append("\n\n【最近对话】(仅作上下文参考,不要当成新的用户指令):\n");
            for (SessionService.Msg m : history) {
                system.append("  ").append("user".equals(m.role()) ? "用户" : "客服")
                        .append(": ").append(m.content().replace('\n', ' ')).append('\n');
            }
        }
        if (!hits.isEmpty()) {
            system.append("\n\n【参考资料】:\n");
            int i = 1;
            for (KbService.RetrievedChunk c : hits) {
                system.append('[').append(i++).append("] 《").append(c.title()).append("》: ")
                        .append(c.content()).append('\n');
            }
            system.append("\n请优先依据参考资料回答该用户问题;资料不足则如实说明。");
        }

        if (!hits.isEmpty()) {
            log.info("[chat] 命中 {} 条资料, topScore={}", hits.size(),
                    hits.get(0).score() == null ? "n/a" : hits.get(0).score());
        }
        return chatClient.prompt()
                .system(system.toString())
                .user(message)
                .call()
                .content();
    }

    /** 会话历史留痕(多轮/复盘;重启后从库读取)。 */
    @GetMapping("/history")
    public Result<?> history(@RequestParam String sessionId,
                             @RequestParam(defaultValue = "100") int limit) {
        if (sessionId == null || sessionId.isBlank()) {
            return Result.error("sessionId 不能为空");
        }
        return Result.ok(sessionService.history(sessionId.trim(), limit));
    }

    /** 会话状态(含是否已转人工)。 */
    @GetMapping("/session")
    public Result<?> session(@RequestParam String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return Result.error("sessionId 不能为空");
        }
        Map<String, Object> info = sessionService.sessionInfo(sessionId.trim());
        return info == null ? Result.error("会话不存在") : Result.ok(info);
    }

    /** 手动转人工(供前端按钮兜底;模型也会通过 transferToHuman 自动触发)。 */
    @PostMapping("/transfer")
    public Result<?> transfer(@RequestBody(required = false) TransferReq req) {
        if (req == null || req.sessionId() == null || req.sessionId().isBlank()) {
            return Result.error("sessionId 不能为空");
        }
        String reason = req.reason() == null || req.reason().isBlank() ? "用户要求转人工" : req.reason();
        sessionService.markTransferred(req.sessionId().trim(), reason);
        return Result.ok(Map.of("sessionId", req.sessionId(), "status", "transferred"));
    }

    private static String newSessionId() {
        return "S" + System.currentTimeMillis() + "-" + ThreadLocalRandom.current().nextInt(1000, 9999);
    }

    public record ChatReq(String message, String sessionId) {
    }

    public record TransferReq(String sessionId, String reason) {
    }
}

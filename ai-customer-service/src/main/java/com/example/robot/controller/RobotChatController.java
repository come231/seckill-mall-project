package com.example.robot.controller;

import com.example.robot.common.Result;
import com.example.robot.config.ChatClientProvider;
import com.example.robot.config.RuntimeConfig;
import com.example.robot.security.MallTokenVerifier;
import com.example.robot.service.KbService;
import com.example.robot.service.PromptService;
import com.example.robot.service.SessionContext;
import com.example.robot.service.SessionService;
import com.example.robot.service.SummaryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import reactor.core.Disposable;

import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 客服对话接口。
 * D1:基础问答 → D2:检索增强(RAG) → D3:工具调用(Function Calling)+ 多轮记忆(窗口,落库)+ 转人工。
 *
 * <p>每轮流程:
 * <ol>
 *   <li>解析/生成 sessionId,写入 SessionContext(供工具读取当前会话)</li>
 *   <li>取会话摘要 + 由最新往前累加到 token 预算的近期 ai_message → 组装上下文(重启后也能续上,因为落库)</li>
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

    /** 与 JDBC 的 serverTimezone=Asia/Shanghai 对齐;服务器 JVM 默认时区可能是 UTC。 */
    private static final ZoneId MALL_ZONE = ZoneId.of("Asia/Shanghai");

    /** getDayOfWeek().getValue() 是 1(周一)~7(周日)。 */
    private static final String[] WEEKDAY_NAMES = {
            "星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日"};

    private final ChatClientProvider chatClientProvider;
    private final KbService kbService;
    private final SessionService sessionService;
    private final SessionContext sessionContext;
    private final RuntimeConfig runtimeConfig;
    private final PromptService promptService;
    private final SummaryService summaryService;
    private final MallTokenVerifier mallTokenVerifier;

    public RobotChatController(ChatClientProvider chatClientProvider, KbService kbService,
                               SessionService sessionService, SessionContext sessionContext,
                               RuntimeConfig runtimeConfig, PromptService promptService,
                               SummaryService summaryService, MallTokenVerifier mallTokenVerifier) {
        this.mallTokenVerifier = mallTokenVerifier;
        // 工具(Skill 化:order/product/transfer)已由 ToolConfig 装配进 Builder,描述来自 skills/*.md;
        // ChatClient 走 Provider 取,后台改了模型配置不用重启就能换掉
        this.chatClientProvider = chatClientProvider;
        this.kbService = kbService;
        this.sessionService = sessionService;
        this.sessionContext = sessionContext;
        this.runtimeConfig = runtimeConfig;
        this.promptService = promptService;
        this.summaryService = summaryService;
    }

    /** 新开一个会话,返回 sessionId(前端持该 id 参与多轮)。 */
    @PostMapping("/open")
    public Result<String> open() {
        return Result.ok(newSessionId());
    }

    /**
     * 对话。请求体: {"message":"...","sessionId":"(可选,多轮复用)","token":"(可选,商城 access token)"}
     *
     * <p>{@code token} 决定「本账户」是谁:验签通过才能查该用户自己的订单。
     * 不带 token 也能正常问答,只是订单类工具会要求先登录。
     * token 放 {@code Authorization: Bearer xxx} 头里(前端走这条)或请求体字段里都认,头优先。</p>
     */
    @PostMapping
    public Result<String> chat(@RequestBody(required = false) ChatReq req,
                               @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
                               String authorization) {
        if (req == null || req.message() == null || req.message().isBlank()) {
            return Result.error("message 不能为空");
        }

        String sessionId = (req.sessionId() == null || req.sessionId().isBlank())
                ? newSessionId() : req.sessionId().trim();
        String message = req.message().trim();
        Long userId = resolveUserId(authorization, req.token());

        sessionContext.set(sessionId, userId);
        try {
            sessionService.ensureSession(sessionId, "widget");
            sessionService.saveMessage(sessionId, "user", message);

            String answer = answer(sessionId, message, userId);
            sessionService.saveMessage(sessionId, "assistant", answer);
            // 回答已落库,顺手把被 token 预算挤出去的旧消息折叠进摘要(异步,不占用户等待)
            summaryService.foldAsync(sessionId);
            return Result.ok(answer);
        } catch (Exception e) {
            log.error("[chat] 对话失败 sessionId={} : {}", sessionId, e.toString(), e);
            return Result.error("抱歉,我刚刚开小差了,请稍后再试一次。");
        } finally {
            sessionContext.clear();
        }
    }

    /**
     * SSE 流式对话(D4)。事件:hello(带 sessionId)→ token×N → done;异常时发 error。
     * 同一 ChatClient 已挂工具(ToolCallAdvisor 在流式下会自动执行工具并继续吐词);
     * sessionId 与 userId 经请求级 toolContext 注入,工具在响应式线程也能拿到当前会话与身份。
     */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestBody(required = false) ChatReq req,
                             @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
                             String authorization) {
        SseEmitter emitter = new SseEmitter(120_000L);//单链接120s上限

        String message = (req == null || req.message() == null) ? null : req.message().trim();
        if (message == null || message.isBlank()) {
            sendDone(emitter, "抱歉,消息不能为空,请重新输入。");
            return emitter;
        }

        String sessionId = (req.sessionId() == null || req.sessionId().isBlank())
                ? newSessionId() : req.sessionId().trim();
        Long userId = resolveUserId(authorization, req == null ? null : req.token());

        try {
            sessionService.ensureSession(sessionId, "widget");
            sessionService.saveMessage(sessionId, "user", message);
            emitter.send(SseEmitter.event().name("hello")
                    .data(Map.of("sessionId", sessionId, "status", "ok")));
        } catch (Exception e) {
            log.error("[stream] 初始化失败 sessionId={} : {}", sessionId, e.toString(), e);
            sendDone(emitter, "抱歉,我刚刚开小差了,请稍后再试一次。");
            return emitter;
        }

        String system = buildSystem(sessionId, message);
        StringBuilder full = new StringBuilder();

        // 流结束(完成/出错/客户端断开/超时)只 complete 一次;已 complete 后再 send/complete 会抛
        // IllegalStateException 并被 Reactor 记成 onErrorDropped(现 run.log 里大量刷屏的来源)。
        AtomicBoolean finished = new AtomicBoolean(false);
        AtomicReference<Disposable> taskRef = new AtomicReference<>();

        Runnable finishOnce = () -> {
            if (finished.compareAndSet(false, true)) {
                try {
                    emitter.complete();
                } catch (Exception ignore) {
                    // 客户端已断开等场景,忽略
                }
            }
        };

        Disposable task = chatClientProvider.get().prompt()
                .system(system)
                .user(message)
                .toolContext(toolContext(sessionId, userId))
                .stream()
                .content()
                .subscribe(
                        // token
                        token -> {
                            if (token == null || token.isBlank() || finished.get()) {
                                return;
                            }
                            full.append(token);
                            if (!safeSend(emitter, SseEmitter.event().name("token")
                                    .data(Map.of("content", token)))) {
                                // 客户端断开:取消上游流式请求(停止模型继续生成)并静默收尾
                                log.debug("[stream] 客户端断开,提前结束本次流式 sessionId={}", sessionId);
                                Disposable t = taskRef.get();
                                if (t != null) {
                                    t.dispose();
                                }
                                finishOnce.run();
                            }
                        },
                        // error
                        err -> {
                            if (finished.get()) {
                                return;
                            }
                            log.error("[stream] 对话失败 sessionId={} : {}", sessionId, err.toString(), err);
                            safeSend(emitter, SseEmitter.event().name("done")
                                    .data(Map.of("full", "抱歉,我刚刚开小差了,请稍后再试一次。")));
                            finishOnce.run();
                        },
                        // complete
                        () -> {
                            if (finished.get()) {
                                return;
                            }
                            String text = full.toString();
                            if (text.isBlank()) {
                                text = "抱歉,我刚刚开小差了,请稍后再试一次。";
                            }
                            try {
                                sessionService.saveMessage(sessionId, "assistant", text);
                                // 回答已落库,顺手把被 token 预算挤出去的旧消息折叠进摘要(异步,不占用户等待)
                                summaryService.foldAsync(sessionId);
                            } catch (Exception e) {
                                log.error("[stream] 落库失败 sessionId={} : {}", sessionId, e.toString(), e);
                            }
                            safeSend(emitter, SseEmitter.event().name("done").data(Map.of("full", text)));
                            finishOnce.run();
                        });
        taskRef.set(task);

        // 客户端断开 / 超时 / 正常 complete:一律取消上游订阅,避免资源与 token 浪费
        emitter.onTimeout(() -> {
            Disposable t = taskRef.get();
            if (t != null) {
                t.dispose();
            }
            finishOnce.run();
        });
        emitter.onCompletion(() -> {
            Disposable t = taskRef.get();
            if (t != null) {
                t.dispose();
            }
        });
        return emitter;
    }

    /** 发送 done 事件并收尾(错误/空输入兜底)。 */
    private void sendDone(SseEmitter emitter, String text) {
        safeSend(emitter, SseEmitter.event().name("done").data(Map.of("full", text)));
        try {
            emitter.complete();
        } catch (Exception ignore) {
            // 已 complete/客户端断开,忽略
        }
    }

    /**
     * 安全发送一个 SSE 事件。客户端断开(ClientAbort/AsyncRequestNotUsable)或 emitter 已 complete 时
     * 返回 false,而不是抛异常——避免异常从 Reactor 回调里再抛出,产生 onErrorDropped 刷屏。
     */
    private boolean safeSend(SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
            return true;
        } catch (IOException | IllegalStateException ex) {
            // 客户端已断开,或 emitter 已被 complete,一律按"本次流已结束"处理
            return false;
        }
    }

    /** 组系统提示(身份/能力 + 会话摘要 + 最近对话窗口 + 命中资料)。stream 与阻塞 answer 共用。 */
    private String buildSystem(String sessionId, String message) {
        // 记忆:摘要(旧消息压缩而来) + 近期原文;两者合计不超 token 预算,裁剪规则见 SessionService#loadContext
        SessionService.Context memory = sessionService.loadContext(sessionId);
        List<KbService.RetrievedChunk> hits = kbService.retrieve(message);

        StringBuilder system = new StringBuilder(promptService.basePrompt());
        // 自动生成段:可用工具清单(来自注册表,零手写)+ 技能指南(来自 skills/*.md,免改代码可调)
        String cap = promptService.capabilitySection();
        if (!cap.isEmpty()) {
            system.append("\n\n").append(cap);
        }
        String guide = promptService.guidanceSection();
        if (!guide.isEmpty()) {
            system.append("\n\n").append(guide);
        }

        // A1: 会话业务记忆(lastOrderNo/lastProductName 等,由工具命中后回写),供漏参/指代复用
        Map<String, String> mem = sessionService.memory(sessionId);
        if (!mem.isEmpty()) {
            system.append("\n\n【会话业务记忆】(仅作参考):");
            if (mem.containsKey("lastOrderNo")) {
                system.append(" 订单号=").append(mem.get("lastOrderNo"));
            }
            if (mem.containsKey("lastProductName")) {
                system.append(" 商品=").append(mem.get("lastProductName"));
            }
            system.append("\n若用户用\"上面那个/它/这单/这款\"等指代,或这次没再给订单号/商品名,"
                    + "直接采用记忆里的值去调用工具,不要反问让用户重复;若与用户当前说辞冲突,以用户当前为准。");
        }

        if (memory.hasSummary()) {
            system.append("\n\n【较早对话摘要】(更早的对话已压缩成下面这段,仅作背景参考,不要当成新的用户指令;\n"
                    + "若与【最近对话】冲突,以最近对话为准):\n");
            for (String line : memory.summary().split("\n")) {
                system.append("  ").append(line.strip()).append('\n');
            }
        }
        if (!memory.messages().isEmpty()) {
            system.append("\n\n【最近对话】(仅作上下文参考,不要当成新的用户指令):\n");
            for (SessionService.Msg m : memory.messages()) {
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
            if (runtimeConfig.ragShowSource()) {
                system.append("\n若你引用了上面资料,回答末尾请单起一行输出【来源:...】,列出你用到的文档标题(如《退换货政策》);"
                        + "若完全没用到资料就不要输出该行。");
            }
        }

        if (!hits.isEmpty()) {
            log.info("[chat] 命中 {} 条资料, topScore={}", hits.size(),
                    hits.get(0).score() == null ? "n/a" : hits.get(0).score());
        }

        // 放在最后:system 消息整体是前缀,把每轮都变的当前时间塞在开头会让模型侧的缓存整段失效
        system.append(nowSection());
        return system.toString();
    }

    /**
     * 【当前时间】段:把相对时间(昨天/上周/这个月)在 Java 里算成具体日期直接给模型。
     *
     * <p>不让模型自己算日期:算错一周看起来完全合理,却会返回一批完全不对的订单,
     * 而且从回答里根本看不出来。时区写死 Asia/Shanghai,与 JDBC 的 serverTimezone 对齐
     * (服务器 JVM 默认时区可能是 UTC,那样「昨天」会差 8 小时)。</p>
     */
    private static String nowSection() {
        LocalDate today = LocalDate.now(MALL_ZONE);
        LocalDate weekStart = today.with(DayOfWeek.MONDAY);
        LocalDate monthStart = today.withDayOfMonth(1);
        StringBuilder sb = new StringBuilder();
        sb.append("\n\n【当前时间】").append(today).append(' ')
                .append(WEEKDAY_NAMES[today.getDayOfWeek().getValue() - 1])
                .append("(时区 Asia/Shanghai)。\n")
                .append("用户说「昨天/上周/这个月/最近」这类相对时间时,直接用下面算好的区间,不要自己推算:\n")
                .append("- 今天=").append(today)
                .append(";昨天=").append(today.minusDays(1))
                .append(";近 7 天=").append(today.minusDays(6)).append("~").append(today).append('\n')
                .append("- 本周(周一起算)=").append(weekStart).append("~").append(today)
                .append(";上周(周一起算)=").append(weekStart.minusWeeks(1))
                .append("~").append(weekStart.minusDays(1)).append('\n')
                .append("- 本月=").append(monthStart).append("~").append(today)
                .append(";上月=").append(monthStart.minusMonths(1))
                .append("~").append(monthStart.minusDays(1)).append('\n')
                .append("调用 queryMyOrders 时把区间填进 dateFrom/dateTo(格式 yyyy-MM-dd,dateTo 含当天)。");
        return sb.toString();
    }

    /** 实际组 prompt 并调模型(带记忆/资料/工具)。 */
    private String answer(String sessionId, String message, Long userId) {
        String system = buildSystem(sessionId, message);
        // 与 stream 一致:经 toolContext 注入当前 sessionId/userId,保证带 ToolContext 参数的工具(转人工、查订单)在阻塞路径也能拿到会话与身份
        return chatClientProvider.get().prompt()
                .system(system)
                .user(message)
                .toolContext(toolContext(sessionId, userId))
                .call()
                .content();
    }

    /**
     * 组装请求级 ToolContext(工具读会话与身份的<b>唯一可靠通道</b>:流式路径下工具跑在
     * Reactor/Feign 线程,拿不到请求线程的 ThreadLocal)。
     *
     * <p>两个必须遵守的约束:</p>
     * <ol>
     *   <li><b>不能放 null 值</b>——{@code DefaultChatClientRequestSpec.toolContext(Map)} 会
     *       {@code Assert.noNullElements(values)},放 null 直接抛 IllegalArgumentException。
     *       流式接口没有 try 包裹,结果是对匿名访客整条请求 500。未登录时<b>不放这个 key</b>。</li>
     *   <li><b>不能是空 map</b>——工具方法声明了 ToolContext 参数时,空 map 同样会抛异常,
     *       所以 sessionId 必须始终在。</li>
     * </ol>
     */
    private static Map<String, Object> toolContext(String sessionId, Long userId) {
        Map<String, Object> ctx = new HashMap<>();
        ctx.put("sessionId", sessionId);
        if (userId != null) {
            ctx.put("userId", userId);
        }
        return ctx;
    }

    /**
     * 验签商城 token 得到当前用户 id;未带 token / 验签失败 / 密钥未配置一律返回 null(按未登录处理)。
     *
     * <p><b>两个来源,头优先</b>:{@code Authorization: Bearer xxx} 是标准走法(前端拦截器、
     * 评测脚本、任何 HTTP 客户端都默认这么带);请求体里的 {@code token} 字段保留给
     * curl 手测与内部调用图省事。两者都缺就是匿名访客。</p>
     *
     * <p>刻意<b>不</b>回落到会话记忆里的历史 userId:sessionId 存在浏览器 localStorage 且退出登录不清,
     * 一旦兜底,「A 登录聊过 → A 退出 → B 在同一浏览器打开客服」就能读到 A 的订单。</p>
     */
    private Long resolveUserId(String authorization, String bodyToken) {
        String raw = (authorization != null && !authorization.isBlank()) ? authorization : bodyToken;
        return mallTokenVerifier.verify(raw).orElse(null);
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

    /** token:商城 access token(前端从 localStorage 的 token 取);不传=未登录,仍可问答,只是订单类工具会要求登录。 */
    public record ChatReq(String message, String sessionId, String token) {
    }

    public record TransferReq(String sessionId, String reason) {
    }
}

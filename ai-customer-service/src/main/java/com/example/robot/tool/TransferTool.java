package com.example.robot.tool;

import com.example.robot.service.SessionContext;
import com.example.robot.service.SessionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * 人工转接 Skill(标记当前会话转人工)。
 * 对外描述与使用指南由 classpath:skills/transferToHuman.md 外置覆盖,免改代码即可调优。
 */
@Component
public class TransferTool {

    private static final Logger log = LoggerFactory.getLogger(TransferTool.class);

    private final SessionContext sessionContext;
    private final SessionService sessionService;

    public TransferTool(SessionContext sessionContext, SessionService sessionService) {
        this.sessionContext = sessionContext;
        this.sessionService = sessionService;
    }

    /**
     * 用户明确要转人工时标记当前会话。
     * sessionId 优先取自 {@link ToolContext}(D4 流式接口经 toolContext 注入,跨线程可靠),
     * 为空则回落 SessionContext 线程本地(阻塞接口路径)。
     */
    @Tool(description = "用户明确表示要转人工客服/找真人/投诉/不想和机器人沟通时调用,用于把当前会话标记为已转人工并记录原因。")
    public String transferToHuman(@ToolParam(description = "用户转人工的原因,如:投诉物流慢", required = false) String reason,
                                  ToolContext toolContext) {
        String sessionId = null;
        if (toolContext != null && toolContext.getContext() != null) {
            Object sid = toolContext.getContext().get("sessionId");
            if (sid != null) {
                sessionId = String.valueOf(sid);
            }
        }
        if (sessionId == null || sessionId.isBlank()) {
            sessionId = sessionContext.current();
        }
        if (sessionId == null || sessionId.isBlank()) {
            return "暂未识别到会话,无法标记转人工,请让用户重试或提供订单号。";
        }
        String r = (reason == null || reason.isBlank()) ? "用户要求转人工" : reason.trim();
        sessionService.markTransferred(sessionId, r);
        log.info("[tool] 会话标记转人工 sessionId={} reason={}", sessionId, r);
        return "已为您转接人工客服。人工客服会在稍后接入,请保持在线;如需尽快处理,可留下手机号或订单号(客服热线 400-800-8888)。";
    }
}

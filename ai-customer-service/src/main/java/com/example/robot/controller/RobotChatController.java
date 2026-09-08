package com.example.robot.controller;

import com.example.robot.common.Result;
import com.example.robot.service.KbService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 客服对话接口。
 * D1:基础问答;D2:检索增强问答(RAG);D3:工具调用与多轮记忆(会话落库)。
 *
 * <p>每次请求先对 message 做知识库检索:
 * <ul>
 *   <li>命中(达到 min-score)→ 组装"参考资料"+ 增强系统提示,要求<b>仅依据资料</b>回答,引用不编造;</li>
 *   <li>未命中 → 走普通问答,但系统提示仍约束不得编造商城政策。</li>
 * </ul>
 * 响应契约保持 {code,msg,data},不破坏 D1。</p>
 */
@RestController
@RequestMapping("/robot/chat")
public class RobotChatController {

    private static final Logger log = LoggerFactory.getLogger(RobotChatController.class);

    /** D2 起使用的完整策略提示:身份 + 铁律(仅依据资料/不编造)。 */
    private static final String SYSTEM_PROMPT =
            "你是某电商商城(seckill)的智能客服助手,名叫「小M」。"
          + "你语气友好、简洁专业,使用中文回答。"
          + "铁律一:只有提供了「参考资料」时才能依据资料回答知识类/政策类问题,回答要忠于资料内容,"
          + "    不得编造或外推资料里没有的条款、价格或政策。"
          + "铁律二:参考资料未覆盖用户问题,或未提供参考资料时,必须先说明「该问题不在我的知识库范围内」,"
          + "    再礼貌建议转人工客服(客服热线 400-800-8888),不要瞎编一个答案。"
          + "铁律三:寒暄问候等闲聊照常回复即可,但涉及商城具体规则(退换货/发货/秒杀/售后/价格)时一律以资料为准。";

    private final ChatClient chatClient;
    private final KbService kbService;

    public RobotChatController(ChatClient.Builder builder, KbService kbService) {
        this.chatClient = builder.build();
        this.kbService = kbService;
    }

    /**
     * 检索增强问答。请求体: {"message":"你们的退换货政策是什么？","sessionId":"可选"}
     * 响应: {code:200,msg:"success",data:"..."}
     */
    @PostMapping
    public Result<String> chat(@RequestBody ChatReq req) {
        if (req == null || req.message() == null || req.message().isBlank()) {
            return Result.error("message 不能为空");
        }
        List<KbService.RetrievedChunk> hits = kbService.retrieve(req.message());
        String answer;
        if (!hits.isEmpty()) {
            answer = chatWithRefs(req.message(), hits);
        } else {
            log.info("[chat] 知识库未命中, 走普通问答: {}", req.message());
            answer = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(req.message())
                    .call()
                    .content();
        }
        return Result.ok(answer);
    }

    /** 检索命中:把片段按编号拼给模型,并强制"仅依据资料"作答。 */
    private String chatWithRefs(String question, List<KbService.RetrievedChunk> hits) {
        StringBuilder refs = new StringBuilder();
        for (int i = 0; i < hits.size(); i++) {
            KbService.RetrievedChunk c = hits.get(i);
            refs.append('[').append(i + 1).append("] 来源《")
                    .append(c.title() == null ? "知识库" : c.title()).append("》:\n")
                    .append(c.content()).append('\n');
        }
        log.info("[chat] 命中 {} 条资料, topScore={}", hits.size(),
                hits.get(0).score() == null ? "n/a" : hits.get(0).score());
        return chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user("请回答下面的用户问题。可以引用上述资料作答;若资料不足以回答,"
                        + "请如实说明不在知识库范围内并建议转人工。\n\n"
                        + "【参考资料】\n" + refs
                        + "\n【用户问题】" + question)
                .call()
                .content();
    }

    /** sessionId 先占位,D3 用于多轮记忆落库。 */
    public record ChatReq(String message, String sessionId) {
    }
}

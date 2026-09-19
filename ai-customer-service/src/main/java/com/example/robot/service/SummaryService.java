package com.example.robot.service;

import com.example.robot.config.ChatClientProvider;
import com.example.robot.config.RuntimeConfig;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * 会话摘要折叠:把被 token 预算挤出窗口的旧消息压缩进 ai_session.summary。
 *
 * <p>为什么要有它:记忆改成「按 token 预算保留最新对话」之后,超出预算的旧内容会被整段丢掉。
 * 丢掉的恰恰是「用户前几轮说过的订单号/商品名」这类仍被指代引用的信息。折叠把这段内容压成
 * 一段短摘要,用很小的预算把旧信息留住,于是「记得住」和「不超预算」同时成立。</p>
 *
 * <p>触发时机:每轮回答落库后异步执行(不占用户等待时间)。折叠本身是「读摘要 + 读被挤出的消息 →
 * 调一次模型合并 → 写回」,没东西可折叠时就是一次查询 + 一次计数,几乎零成本。</p>
 *
 * <p>并发与幂等:</p>
 * <ul>
 *   <li>同一会话同一时刻只允许一个折叠在跑(会话级 in-flight 标记),避免两个任务互相覆盖;</li>
 *   <li>写回时用 {@code summary_upto_id < ?} 做原子守卫,天然「只前进不后退」;</li>
 *   <li>任何异常只记日志:摘要折叠失败最多是「以后记性差点」,绝不能让对话失败。</li>
 * </ul>
 */
@Service
public class SummaryService {

    private static final Logger log = LoggerFactory.getLogger(SummaryService.class);

    /** 至少攒够这么多条被挤出的消息才值得调一次模型(否则每轮都折,纯烧钱)。 */
    private static final int MIN_FOLD_MESSAGES = 4;
    /** 或者:单条消息就够大(用户贴了一大段描述),不必等够条数。 */
    private static final int BIG_MESSAGE_TOKENS = 500;
    /** 一次折叠最多回看的消息条数(防止一次压缩把整段历史都塞进摘要请求)。 */
    private static final int MAX_FOLD_MESSAGES = 60;

    private final SessionService sessionService;
    private final ChatClientProvider chatClientProvider;
    private final PromptService promptService;
    private final RuntimeConfig runtimeConfig;
    private final TokenCounter tokenCounter;

    /** 会话级 in-flight 标记:同一个 sessionId 的折叠任务串行执行。 */
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    /**
     * 折叠是后台活儿,但<b>不能用单线程</b>:模型端不可达时 Spring AI 的 RetryUtils 会带退避重试,
     * 一次折叠可能占住线程几十秒(实测连不上时按分钟计)。单线程会让所有会话的折叠排队卡死,
     * 用两个线程兜住这种「一个请求吊住整条流水线」的情况。
     */
    private final ExecutorService executor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "session-summary");
        t.setDaemon(true);
        return t;
    });

    public SummaryService(SessionService sessionService, ChatClientProvider chatClientProvider,
                          PromptService promptService, RuntimeConfig runtimeConfig, TokenCounter tokenCounter) {
        this.sessionService = sessionService;
        this.chatClientProvider = chatClientProvider;
        this.promptService = promptService;
        this.runtimeConfig = runtimeConfig;
        this.tokenCounter = tokenCounter;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 一轮对话结束后调用:异步检查并折叠。方法本身立即返回,不阻塞用户响应。
     * sessionId 为空 / 折叠被开关关掉 / 已有任务在跑,都直接跳过。
     */
    public void foldAsync(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        if (!runtimeConfig.memorySummaryEnabled()) {
            return;
        }
        if (!inFlight.add(sessionId)) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    fold(sessionId);
                } catch (Exception e) {
                    log.warn("[summary] 折叠失败 sessionId={} : {}", sessionId, e.toString(), e);
                } finally {
                    inFlight.remove(sessionId);
                }
            });
        } catch (RejectedExecutionException e) {
            // 关闭中:丢掉这次折叠即可,下次对话还会再触发
            inFlight.remove(sessionId);
        }
    }

    /** 折叠逻辑(包内可见,便于测试/手动触发)。返回是否真的写入了新摘要。 */
    boolean fold(String sessionId) {
        // 摘要正文取「库里原样」的一份用于合并:loadContext 交出来的是按预算裁过的,拿它当输入
        // 会把上次裁掉的内容永久丢掉
        SessionService.SummaryState state = sessionService.summaryState(sessionId);
        SessionService.Context ctx = sessionService.loadContext(sessionId);
        // 窗口没满:旧消息还都在原文里,没什么可折的
        if (ctx.windowFromId() <= 0 || ctx.newestId() <= 0) {
            return false;
        }
        // 被挤出窗口的区间 = (已并入摘要的 id, 保留窗口的最旧 id)
        long cutoff = ctx.windowFromId();
        List<SessionService.Msg> evicted;
        try {
            evicted = sessionService.messagesBetween(sessionId, state.uptoId(), cutoff, MAX_FOLD_MESSAGES);
        } catch (Exception e) {
            log.warn("[summary] 读取待折叠消息失败 sessionId={} : {}", sessionId, e.toString());
            return false;
        }
        if (evicted.isEmpty()) {
            return false;
        }

        int foldTokens = 0;
        for (SessionService.Msg m : evicted) {
            foldTokens += tokenCounter.count(m.content()) + TokenCounter.PER_MESSAGE_OVERHEAD;
        }
        if (evicted.size() < MIN_FOLD_MESSAGES && foldTokens < BIG_MESSAGE_TOKENS) {
            // 只挤出零星几条短消息,等攒多点再折——省下来的模型调用比这点信息值钱
            return false;
        }

        String prompt = promptService.summaryPrompt();
        if (prompt.isEmpty()) {
            log.warn("[summary] 缺少 prompt/summary.md,跳过折叠 sessionId={}", sessionId);
            return false;
        }

        String existing = state.summary();
        String merged = merge(prompt, existing, evicted);
        if (merged == null || merged.isBlank()) {
            return false;
        }
        // 兜底再裁一次:模型不一定听话,超预算的摘要会在下一轮把原文挤没
        int limit = Math.max(1, runtimeConfig.memorySummaryTokens());
        String capped = tokenCounter.tail(merged.trim(), limit);
        long newUpto = evicted.get(evicted.size() - 1).id();

        boolean written = sessionService.updateSummary(sessionId, capped, newUpto);
        if (written) {
            log.info("[summary] 已折叠 sessionId={} 并入 {} 条/{}(t) → 摘要 {} 条:{}(t) 原摘要={}(t) uptoId={}",
                    sessionId, evicted.size(), foldTokens, capped.length(), tokenCounter.count(capped),
                    tokenCounter.count(existing), newUpto);
        } else {
            log.debug("[summary] 已有更新的折叠结果,本次丢弃 sessionId={}", sessionId);
        }
        return written;
    }

    /** 调模型合并「已有摘要 + 新被挤出的对话」;失败返回 null(保留原摘要不倒退)。 */
    private String merge(String systemPrompt, String existing, List<SessionService.Msg> evicted) {
        StringBuilder user = new StringBuilder();
        if (existing.isBlank()) {
            user.append("【已有摘要】(无,这是第一次压缩)\n\n");
        } else {
            user.append("【已有摘要】\n").append(existing).append("\n\n");
        }
        user.append("【新增对话】\n");
        List<String> lines = new ArrayList<>(evicted.size());
        for (SessionService.Msg m : evicted) {
            lines.add(("user".equals(m.role()) ? "用户" : "客服") + ": " + m.content().replace('\n', ' '));
        }
        user.append(String.join("\n", lines));
        int limit = Math.max(1, runtimeConfig.memorySummaryTokens());
        // 中文按 1 字 ≈ 1 token 估个上限,让模型有个具体数可依,别写飞
        user.append("\n\n请输出合并后的摘要正文,不超过 ").append(limit)
                .append(" 个 token(约 ").append(limit).append(" 个汉字)。只输出摘要,不要任何标题或解释。");

        try {
            String out = chatClientProvider.plain().prompt()
                    .system(systemPrompt)
                    .user(user.toString())
                    .call()
                    .content();
            return out == null ? null : out.trim();
        } catch (Exception e) {
            log.warn("[summary] 模型压缩调用失败,保留原摘要: {}", e.toString());
            return null;
        }
    }
}

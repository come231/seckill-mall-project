package com.example.robot.service;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import com.knuddels.jtokkit.api.IntArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * token 计数:记忆上下文按「预算」裁剪的唯一依据。
 *
 * <p>用 jtokkit 的 CL100K_BASE 编码器实际分词,而不是按字符数估算——估算误差在中文上能差一倍,
 * 会让预算形同虚设。DeepSeek 的词表与 CL100K 不同,计数有 10% 上下偏差,对「别超预算」这个用途足够。</p>
 *
 * <p>分词器是懒加载的单例(cl100k 词表首次使用时才从 jar 里解开);万一加载失败或单条文本触发
 * jtokkit 的超长保护,退回<b>保守估算</b>(中文 1 字 = 1 token、其余 4 字符 = 1 token),
 * 宁可少塞几条消息,也不能因为计数组件挂掉就让对话整体失败。</p>
 */
@Component
public class TokenCounter {

    private static final Logger log = LoggerFactory.getLogger(TokenCounter.class);

    /** 每条消息除正文外的固定开销(role 标记 + 换行等,按聊天协议的粗略值)。 */
    public static final int PER_MESSAGE_OVERHEAD = 4;

    private volatile boolean initialized;
    private Encoding encoding;

    /** 文本的 token 数;null/空串为 0。 */
    public int count(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        Encoding enc = encoding();
        if (enc == null) {
            return estimate(text);
        }
        try {
            return enc.countTokens(text);
        } catch (Exception e) {
            log.warn("[token] 分词失败,本次退回估算: {}", e.toString());
            return estimate(text);
        }
    }

    /**
     * 取文本<b>末尾</b>不超过 maxTokens 个 token 的部分(按 token 边界精确切,不会切出半个字)。
     * 摘要超预算时用这个裁:摘要也是按时间写的,越靠后越接近当前,尾部比头部更该留。
     */
    public String tail(String text, int maxTokens) {
        if (text == null || text.isEmpty() || maxTokens <= 0) {
            return "";
        }
        Encoding enc = encoding();
        if (enc == null) {
            return estimate(text) <= maxTokens ? text : text.substring(Math.max(0, text.length() - maxTokens));
        }
        try {
            IntArrayList tokens = enc.encode(text);
            int size = tokens.size();
            if (size <= maxTokens) {
                return text;
            }
            IntArrayList head = new IntArrayList(maxTokens);
            for (int i = size - maxTokens; i < size; i++) {
                head.add(tokens.get(i));
            }
            return enc.decode(head);
        } catch (Exception e) {
            log.warn("[token] 截断失败,本次原样返回: {}", e.toString());
            return text;
        }
    }

    /** 计数是否走的是真实分词器(供启动日志/自检判断)。 */
    public boolean precise() {
        return encoding() != null;
    }

    private Encoding encoding() {
        if (!initialized) {
            synchronized (this) {
                if (!initialized) {
                    try {
                        encoding = Encodings.newLazyEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);
                        log.info("[token] 分词器已就绪:{} (记忆窗口按 token 预算裁剪)", encoding.getName());
                    } catch (Throwable t) {
                        // NoClassDefFound / 词表资源缺失都归到这里:降级不降功能
                        log.error("[token] 分词器初始化失败,记忆裁剪退回字符估算: {}", t.toString());
                    }
                    initialized = true;
                }
            }
        }
        return encoding;
    }

    /** 零依赖兜底估算:中文/日文等表意字符按 1 char = 1 token,ASCII 按 4 char = 1 token。 */
    private static int estimate(String text) {
        int wide = 0;
        int narrow = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isWide(c)) {
                wide++;
            } else {
                narrow++;
            }
        }
        return wide + (narrow + 3) / 4;
    }

    private static boolean isWide(char c) {
        Character.UnicodeBlock b = Character.UnicodeBlock.of(c);
        return b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                || b == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
                || b == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION
                || b == Character.UnicodeBlock.HIRAGANA
                || b == Character.UnicodeBlock.KATAKANA
                || b == Character.UnicodeBlock.HANGUL_SYLLABLES
                || b == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS;
    }
}

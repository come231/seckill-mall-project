package com.example.robot.service;

import java.util.ArrayList;
import java.util.List;

//输入原始文本
//    ↓
//\r\n → \n 统一换行符
//    ↓
//splitParagraphs：按空行分割段落 + 合并短行
//    ↓
//遍历段落，往buffer累积文本
//    ├─ buffer+当前段落超过目标长度 → flush刷出一块（保留尾部重叠到新buffer）
//    ├─ 单段本身超长 → hardSplit硬切多个重叠子块直接加入结果
//    └─ 长度合适 → 追加进buffer
//    ↓
//循环结束，刷出剩余buffer
//    ↓
//返回切块列表

/**
 * 知识文本切块。策略:按段落/换行聚合,块尽量接近 targetLength(字符),
 * 相邻块保留 overlapLength 字符重叠,避免语义在边界被切断。
 * 中文按字符切即可(UTF-16 char 对中文 BMP 一个字符),简捷够用。
 */
public final class KbChunking {

    private KbChunking() {
    }

    /** 目标块长度(字符) */
    private static final int TARGET_LENGTH = 260;
    /** 相邻块重叠(字符) */
    private static final int OVERLAP = 40;

    public static List<String> chunk(String text) {
        return chunk(text, TARGET_LENGTH, OVERLAP);
    }

    static List<String> chunk(String text, int targetLength, int overlap) {
        if (text == null || text.isBlank()) {
            return new ArrayList<>();
        }
        String body = text.replace("\r\n", "\n").trim();
        List<String> paragraphs = splitParagraphs(body);

        List<String> result = new ArrayList<>();
        StringBuilder buffer = new StringBuilder();
        for (String p : paragraphs) {
            if (buffer.length() > 0 && buffer.length() + p.length() > targetLength) {
                flush(buffer, result, overlap);
            }
            if (p.length() > targetLength) {
                // 单段过长:按 targetLength-overlap 硬切
                for (String piece : hardSplit(p, targetLength, overlap)) {
                    result.add(piece.trim());
                }
            } else {
                if (buffer.length() > 0) {
                    buffer.append('\n');
                }
                buffer.append(p);
            }
        }
        if (buffer.length() > 0) {
            flush(buffer, result, overlap);
        }
        return result;
    }

    /** 按空行切段落,并合并过短行 */
    private static List<String> splitParagraphs(String body) {
        String[] raw = body.split("\n\\s*\n");
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String r : raw) {
            String t = r.replaceAll("\n+", "\n").trim();
            if (t.isEmpty()) {
                continue;
            }
            if (cur.length() > 0 && cur.length() + t.length() > TARGET_LENGTH) {
                out.add(cur.toString());
                cur.setLength(0);
            }
            if (cur.length() > 0) {
                cur.append('\n');
            }
            cur.append(t);
        }
        if (cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }

    private static void flush(StringBuilder buffer, List<String> out, int overlap) {
        String block = buffer.toString().trim();
        if (!block.isEmpty()) {
            out.add(block);
        }
        buffer.setLength(0);
        if (overlap > 0) {
            // 保留上一块尾部 overlap 字符,保证下块上下文衔接
            String tail = block.substring(Math.max(0, block.length() - overlap));
            buffer.append(tail);
        }
    }

    /** 超长段落硬切 */
    private static List<String> hardSplit(String p, int targetLength, int overlap) {
        List<String> pieces = new ArrayList<>();
        int step = targetLength - overlap;
        int i = 0;
        while (i < p.length()) {
            int end = Math.min(p.length(), i + targetLength);
            String piece = p.substring(i, end).trim();
            if (!piece.isEmpty()) {
                pieces.add(piece);
            }
            i = Math.max(i + 1, end - overlap);
            if (i >= p.length()) {
                break;
            }
        }
        return pieces;
    }
}

package com.seckill.common.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 客服机器人等只读入口的日期参数解析。
 *
 * <p>为什么需要「宽容解析」而不是直接 {@code LocalDate.parse}:这些参数<b>由大模型填</b>,
 * 它会递上来 {@code "2026-09-01T00:00:00"}、带空格的、甚至 {@code "上周"} 这类自然语言。
 * 前两种应当容错(只取日期段),最后一种应当明确报错而不是静默当成"无条件"——
 * 静默放行会让「查上个月的订单」变成「查全部订单」,回复看着正常但答案是错的。</p>
 *
 * <p>HTTP({@code OrderInternalController})与 Dubbo({@code OrderRpcServiceImpl})两条入口
 * 共用本类。原先这段逻辑只存在于 controller 里,换成 Dubbo 后必须共用,否则两边容错行为
 * 迟早分叉,出现"走网关能查、直连 RPC 查不到"这种极难定位的差异。</p>
 */
public final class IsoDateUtils {

    private IsoDateUtils() {
    }

    /**
     * 宽容解析 {@code yyyy-MM-dd}。
     *
     * @param raw   原始值;null 或空白 → 返回 null(表示不加该条件)
     * @param field 字段名,只用于拼错误信息
     * @return 解析结果;入参为空时返回 null
     * @throws DateTimeParseException 格式不合法
     */
    public static LocalDate parseDate(String raw, String field) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String text = raw.trim();
        if (text.length() > 10) {
            // 容错:模型偶尔会带时间部分(2026-09-01T00:00:00),只取日期段
            text = text.substring(0, 10);
        }
        try {
            return LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (DateTimeParseException e) {
            throw new DateTimeParseException(field + " 日期格式应为 yyyy-MM-dd", text, 0, e);
        }
    }

    /**
     * 按 {@link CommonUtil#DATE_TIME_FORMAT} 格式化;入参为 null 时返回 null。
     *
     * <p>转 RPC DTO 时<b>必须</b>走这里手写 set:Spring 的 {@code BeanUtils.copyProperties}
     * 遇到 {@code LocalDateTime → String} 是静默跳过(不抛异常、值为 null),不会报错。</p>
     */
    public static String formatDateTime(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.format(DateTimeFormatter.ofPattern(CommonUtil.DATE_TIME_FORMAT));
    }
}

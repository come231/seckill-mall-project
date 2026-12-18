package com.seckill.common.dto;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;
import lombok.Data;

/**
 * 订单主表 + 明细投影(对应 seckill-order 的 OrderVO),供客服机器人等只读 RPC 调用。
 *
 * <p><b>时间字段是 String 而不是 LocalDateTime</b>,三个原因:</p>
 * <ol>
 *   <li>消费端(AI 客服)的投影 record 本来就用 String,转换零成本;</li>
 *   <li>与改造前的 HTTP+JSON 路径语义一致,话术不会因为换协议而变;</li>
 *   <li>把 java.time 挡在 RPC 边界外,避免 provider/consumer 两侧序列化行为差异。</li>
 * </ol>
 *
 * <p>⚠ 因此 {@code payTime}/{@code createTime} <b>不能</b>靠 {@code BeanConvertUtils.convert}
 * 从 {@code OrderVO} 拷过来:底层 Spring {@code BeanUtils.copyProperties} 遇到
 * {@code LocalDateTime → String} 是<b>静默跳过</b>(不抛异常、值为 null),必须手写 set。
 * 格式化用 {@code CommonUtil.DATE_TIME_FORMAT}。</p>
 */
@Data
public class OrderDetailDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
    private String orderNo;
    private Long userId;
    private BigDecimal totalAmount;
    private Integer status;
    /** 格式 yyyy-MM-dd HH:mm:ss;未支付时为 null。 */
    private String payTime;
    /** 格式 yyyy-MM-dd HH:mm:ss。 */
    private String createTime;
    private List<OrderItemDTO> items;
}

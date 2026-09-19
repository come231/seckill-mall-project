package com.seckill.common.dto;

import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Data;

/** RocketMQ 事务消息本地事务参数：与半消息一起发送，在 executeLocalTransaction 中落库。 */
@Data
public class OrderCreateTxArg implements Serializable {

    private static final long serialVersionUID = 1L;

    public enum Kind {
        SINGLE, CART
    }

    private Kind kind;
    private String orderNo;
    private Long userId;

    /** 单商品 */
    private Long productId;

    private Integer num;
    private ProductDTO product;

    /** 购物车合并单 */
    private LinkedHashMap<Long, Integer> merged;

    private Map<Long, ProductDTO> productMap;
    private List<Map<String, Object>> stockItems;

    //单个商品
    public static OrderCreateTxArg single(
                    String orderNo, Long userId, Long productId, Integer num, ProductDTO product) {
        OrderCreateTxArg a = new OrderCreateTxArg();
        a.kind = Kind.SINGLE;
        a.orderNo = orderNo;
        a.userId = userId;
        a.productId = productId;
        a.num = num;
        a.product = product;
        return a;
    }
    //购物车
    public static OrderCreateTxArg cart(
                    String orderNo,
                    Long userId,
                    LinkedHashMap<Long, Integer> merged,
                    Map<Long, ProductDTO> productMap,
                    List<Map<String, Object>> stockItems) {
        OrderCreateTxArg a = new OrderCreateTxArg();
        a.kind = Kind.CART;
        a.orderNo = orderNo;
        a.userId = userId;
        a.merged = merged;
        a.productMap = productMap;
        a.stockItems = stockItems;
        return a;
    }
}

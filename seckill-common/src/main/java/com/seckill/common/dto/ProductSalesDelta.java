package com.seckill.common.dto;

import java.io.Serializable;
import lombok.Data;

/**
 * 订单确认收货时按商品行累加销量
 */
@Data
public class ProductSalesDelta implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long productId;
    /** 购买件数，对应订单行 buy_num */
    private Integer num;
}

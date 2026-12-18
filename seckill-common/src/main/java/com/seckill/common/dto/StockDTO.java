package com.seckill.common.dto;

import java.io.Serializable;
import lombok.Data;

/**
 * 库存投影,供客服机器人等只读 RPC 调用。
 *
 * <p><b>库存在 stock 表,product 表的 num 是销量</b>,两者不可混用——客服报库存必须走这里。
 * {@code data=null} 表示该商品还没有库存行。</p>
 */
@Data
public class StockDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long productId;
    /** 总库存。 */
    private Integer stockNum;
    /** 秒杀配额。 */
    private Integer seckillStock;
}

package com.seckill.cart.dto;

import java.io.Serializable;
import lombok.Data;

/** 登录后合并本机 localStorage 购物车时使用的行 */
@Data
public class CartImportLineRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long productId;
    private Integer quantity;
}

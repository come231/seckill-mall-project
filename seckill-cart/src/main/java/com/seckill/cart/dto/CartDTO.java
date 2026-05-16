package com.seckill.cart.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 购物车DTO
 * 包含购物车汇总信息
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/26
 * @description TODO: 购物车DTO
 */
@Data
public class CartDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 购物车商品列表
     */
    private List<CartItemDTO> items;

    /**
     * 商品总数量
     */
    private Integer totalQuantity;

    /**
     * 商品种类数
     */
    private Integer totalType;

    /**
     * 选中商品总数量
     */
    private Integer selectedQuantity;

    /**
     * 选中商品总金额
     */
    private BigDecimal selectedAmount;

    /**
     * 是否全选
     */
    private Boolean allSelected;

    /**
     * 是否有失效商品
     */
    private Boolean hasInvalidItem;

    /**
     * 是否有库存不足商品
     */
    private Boolean hasStockInsufficient;

    /**
     * 是否有价格变动商品
     */
    private Boolean hasPriceChanged;
}

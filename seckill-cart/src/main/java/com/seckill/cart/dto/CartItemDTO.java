package com.seckill.cart.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 购物车项DTO
 * 用于前后端数据传输
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/26
 * @description TODO: 购物车项DTO
 */
@Data
public class CartItemDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 购物车项ID
     */
    private Long id;

    /**
     * 用户ID
     */
    private Long userId;

    /**
     * 商品ID
     */
    private Long productId;

    /**
     * SKU ID
     */
    private Long skuId;

    /**
     * 商品名称
     */
    private String productName;

    /**
     * 商品图片
     */
    private String productImage;

    /**
     * 商品价格（加入购物车时的价格）
     */
    private BigDecimal price;

    /**
     * 商品当前价格（实时价格）
     */
    private BigDecimal currentPrice;

    /**
     * 商品数量
     */
    private Integer quantity;

    /**
     * 是否选中（0-未选中，1-已选中）
     */
    private Integer selected;

    /**
     * 商品状态（0-下架，1-上架）
     */
    private Integer productStatus;

    /**
     * 库存数量
     */
    private Integer stockNum;

    /**
     * 是否库存不足
     */
    private Boolean stockInsufficient;

    /**
     * 是否价格变动
     */
    private Boolean priceChanged;

    /**
     * 加入购物车时间
     */
    private LocalDateTime addTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 小计金额
     */
    public BigDecimal getSubtotal() {
        if (price == null || quantity == null) {
            return BigDecimal.ZERO;
        }
        return price.multiply(BigDecimal.valueOf(quantity));
    }
}

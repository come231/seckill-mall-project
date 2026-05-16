package com.seckill.cart.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.seckill.common.core.BaseEntity;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 购物车项实体类（数据库冷存储）
 * 存储3个月前不常访问的购物车数据
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/26
 * @description TODO: 购物车项实体类
 */
@Data
@TableName("cart_item")
public class CartItem extends BaseEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    @TableId(type = IdType.AUTO)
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
     * SKU ID（支持多规格）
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
     * 库存数量（缓存，非实时）
     */
    private Integer stockNum;


    /**
     * 是否删除（0-未删除，1-已删除）
     */
    private Integer deleted;
}

package com.seckill.product.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.seckill.common.core.BaseEntity;
import lombok.Data;

@Data
@TableName("product")
public class Product extends BaseEntity {
    @TableId(type = IdType.AUTO)
    private Long id;

    private String productName;
    private BigDecimal price;
    private String description;

    @TableField("STATUS")
    private Integer status;

    private String image;
    private Long categoryId;
    private Long num;
    private BigDecimal seckillPrice;
    private String brand;
}

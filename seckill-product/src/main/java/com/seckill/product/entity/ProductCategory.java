package com.seckill.product.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

import com.seckill.common.core.BaseEntity;
import lombok.Data;

@Data
@TableName("product_category")
public class ProductCategory extends BaseEntity {
    @TableId(type = IdType.AUTO)
    private Long id;

    private String categoryName;
    private Long parentId;
    private Integer sort;
    private Integer status;
}

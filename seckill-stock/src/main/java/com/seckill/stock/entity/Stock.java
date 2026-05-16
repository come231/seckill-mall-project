package com.seckill.stock.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

import com.seckill.common.core.BaseEntity;
import lombok.Data;

@Data
@TableName("stock")
public class Stock extends BaseEntity {
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long productId;
    private Integer stockNum;
    private Integer seckillStock;

    @TableField("VERSION")
    private Integer version;
}

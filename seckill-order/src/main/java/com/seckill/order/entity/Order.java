package com.seckill.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.seckill.common.core.BaseEntity;
import lombok.Data;

@Data
@TableName("`order`")
public class Order extends BaseEntity {
    @TableId(type = IdType.AUTO)
    private Long id;

    private String orderNo;
    private Long userId;
    private BigDecimal totalAmount;

    @TableField("STATUS")
    private Integer status;
    private Integer stock;
    private LocalDateTime payTime;
}

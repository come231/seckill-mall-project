package com.seckill.common.vo;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

@Data
public class ProductVo implements Serializable {
    private Long id;
    private String productName;
    private BigDecimal price;
    private String description;
    private String image;
    private BigDecimal seckillPrice;
    private Long num;
    private String brand;
}

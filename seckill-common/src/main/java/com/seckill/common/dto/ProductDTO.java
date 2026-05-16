package com.seckill.common.dto;

import java.io.Serializable;
import java.math.BigDecimal;
import lombok.Data;

@Data
public class ProductDTO implements Serializable {
    private Long id;
    private String productName;
    private BigDecimal price;
    private String description;
    private String image;
    private Integer status;
    private BigDecimal seckillPrice;
    private Long categoryId;
    private Long num;
    private String brand;
}

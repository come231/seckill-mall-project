package com.seckill.common.dto;

import java.io.Serializable;
import lombok.Data;

@Data
public class CartOrderLineDTO implements Serializable {
    private Long productId;
    private Integer num;
}

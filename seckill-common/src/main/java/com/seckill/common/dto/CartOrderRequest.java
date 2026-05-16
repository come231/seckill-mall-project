package com.seckill.common.dto;

import java.io.Serializable;
import java.util.List;
import lombok.Data;

@Data
public class CartOrderRequest implements Serializable {
    private List<CartOrderLineDTO> lines;
}

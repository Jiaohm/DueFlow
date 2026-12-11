package com.dueflow.product;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("products")
public class Product {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long shopId;
    private String name;
    private BigDecimal price;
    private String status;

    public enum Status {
        ON_SALE, OFF_SALE
    }
}

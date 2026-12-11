package com.dueflow.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 【修改为】W5-B：原请求带 userId 和 amount，前端可以替别人下单、自定价格。
 * 现在 userId 来自登录态，amount 由服务端按商品单价 × 数量 - 券折扣计算。
 */
public record CreateOrderRequest(
        @NotNull Long shopId,
        @NotEmpty List<@Valid Item> items,
        Long couponId
) {
    public record Item(
            @NotNull Long productId,
            @NotNull @Min(1) Integer quantity
    ) {
    }
}

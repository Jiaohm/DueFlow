package com.dueflow.coupon;

import com.dueflow.auth.UserContext;
import com.dueflow.common.BizException;
import com.dueflow.config.DemoProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/**
 * 发券的 userId 来自登录态，券带抵扣金额。
 */
@RestController
@RequestMapping("/api/coupons")
@RequiredArgsConstructor
public class CouponController {

    private final CouponService couponService;
    private final DemoProperties properties;

    // request: {"expireInSeconds":600,"discount":10}
    @PostMapping
    public Coupon issue(@RequestBody @Valid IssueCouponRequest request,
                        @RequestHeader(value = "X-Admin-Token", required = false) String adminToken) {
        if (!properties.adminToken().equals(adminToken)) {
            throw new BizException("无权发券");
        }
        return couponService.issue(UserContext.get(), request.expireInSeconds(), request.discount());
    }

    @GetMapping("/{id}")
    public Coupon get(@PathVariable Long id) {
        return couponService.get(UserContext.get(), id);
    }

    public record IssueCouponRequest(
            @Min(1) Long expireInSeconds,
            @DecimalMin("0.01") BigDecimal discount
    ) {
    }
}

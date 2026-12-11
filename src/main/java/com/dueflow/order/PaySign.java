package com.dueflow.order;

import org.springframework.util.DigestUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;

/**
 * 模拟第三方支付验签。真实系统是 RSA/国密 + 平台公钥，这里用固定密钥的 MD5 演示。
 */
public final class PaySign {

    private static final String SECRET = "demo-secret";


    public static String sign(Long orderId, String payNo, BigDecimal amount) {
        long cents = amount.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
        String raw = orderId + ":" + payNo + ":" + cents + ":" + SECRET;
        return DigestUtils.md5DigestAsHex(raw.getBytes(StandardCharsets.UTF_8));
    }
    // 验签，，如果有人直接 POST /api/pay/notify {"orderId":18640,"payNo":"xxx","sign":"随便填"}
    //→ 不验签的话，订单直接被改成 PAID，一分钱没付
    public static boolean verify(Long orderId, String payNo, BigDecimal amount, String sign) {
        return amount != null && sign != null && sign.equals(sign(orderId, payNo, amount));
    }

    private PaySign() {
    }
}

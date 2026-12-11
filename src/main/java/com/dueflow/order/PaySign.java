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

    /**
     * 【修改为】Tier A：原签名只覆盖 orderId + payNo，金额不在签名里。
     * 攻击者拿到合法 payNo 后可以伪造“支付成功”而不改金额，服务端无法发现。
     * 现在把金额按“分”纳入签名；用整数分避免 50.0/50.00 的字符串格式差异。
     */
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

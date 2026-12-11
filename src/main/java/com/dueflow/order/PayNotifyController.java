package com.dueflow.order;

import com.dueflow.common.BizException;
import com.dueflow.config.DemoProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 模拟第三方支付回调：真实系统由支付平台调用，不走用户登录态。
 */
@RestController
@RequestMapping("/api/pay")
@RequiredArgsConstructor
public class PayNotifyController {

    private final OrderService orderService;
    private final DemoProperties properties;

    @PostMapping("/notify")     //真实回调（要自己算签名）
    public Map<String, String> notify(@RequestBody @Valid NotifyRequest request) {
        // 【修改为】Tier A：原回调只验 orderId/payNo，不验金额；现在金额也参与验签。
        orderService.payNotify(request.orderId(), request.payNo(), request.amount(),
                request.sign(), request.success());
        return Map.of("code", "SUCCESS");
    }

    /**
     * 演示用：模拟支付平台“支付成功”，后端生成合法签名后走同一回调逻辑。
     * 真实系统不会暴露这个接口，管理页用它替代浏览器计算 MD5。
     * 【修改为】Tier A：原接口无条件可用；现在受 dueflow.mock-pay-enabled 开关控制，
     * 生产环境配置 false 即可关闭，避免伪造支付成功。
     */
    @PostMapping("/mock-success")    // 演示用，后端自己生成合法签名
    public Map<String, String> mockSuccess(@RequestBody @Valid MockRequest request) {
        if (!properties.mockPayEnabled()) {
            throw new BizException("mock pay disabled");
        }
        Order order = orderService.getForPay(request.orderId());
        if (order == null) {
            throw new BizException("订单不存在");
        }
        // 金额从订单取，避免演示接口自己传一个错误金额。
        orderService.payNotify(order.getId(), request.payNo(), order.getAmount(),
                PaySign.sign(order.getId(), request.payNo(), order.getAmount()), true);
        return Map.of("code", "SUCCESS");
    }

    public record NotifyRequest(
            @NotNull Long orderId,
            @NotNull String payNo,
            // 【修改为】Tier A：回调必须带金额，服务端会与订单金额比对。
            @NotNull BigDecimal amount,
            @NotNull String sign,
            boolean success
    ) {
    }

    public record MockRequest(
            @NotNull Long orderId,
            @NotNull String payNo
    ) {
    }
}

package com.dueflow.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/**
 * 演示级登录：userId 换 token，不校验密码。
 * 目的不是账号体系，而是让后续请求的 userId 来自登录态，不能由请求体伪造。
 */
// 登录换 token 存 Redis、拦截器写 UserContext、匿名 401
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    // 30分钟过期
    private static final Duration TTL = Duration.ofMinutes(30);
    private static final String KEY = "auth:token:";

    private final StringRedisTemplate redis;

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody @Valid LoginRequest request) {
        String token = UUID.randomUUID().toString().replace("-", "");
        // redis SET auth:token:<token> = "1" EX 1800
        redis.opsForValue().set(KEY + token, request.userId().toString(), TTL);
        // 这里不校验密码（演示级）。真实系统要查用户表、验密码/短信码。
        // token就在请求的Authorization中
        return Map.of("token", token, "userId", request.userId());
    }

    public record LoginRequest(@NotNull Long userId) {
    }
}

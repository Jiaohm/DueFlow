package com.dueflow.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)                 // 才能真正生效
                // 这些请求头里都有token，从中提取userid
                .addPathPatterns("/api/**")          // 在哪些url上执行
                // 登录、第三方支付回调、管理接口不走用户 token
                .excludePathPatterns("/api/auth/**", "/api/pay/**", "/api/admin/**");
    }
}

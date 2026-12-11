package com.dueflow.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * 从 Authorization: Bearer &lt;token&gt; 取 userId，写入 UserContext。
 * 登录接口、支付回调、管理接口不拦截。
 */

/**
 * Spring MVC，由 DispatcherServlet 调用
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private static final String KEY = "auth:token:";

    private final StringRedisTemplate redis;

    @Override          // 拦截器,controller之前生效
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String header = request.getHeader("Authorization");
        String token = header != null && header.startsWith("Bearer ") ? header.substring(7) : null;
        // 得到userId
        String userId = token == null ? null : redis.opsForValue().get(KEY + token);
        if (userId == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"message\":\"未登录或登录已过期\"}");
            return false;
        }
        // 把userid写入线程本地变量中
        UserContext.set(Long.valueOf(userId));
        return true;
    }

    @Override                     // 拦截器,controller之后生效，无论正常还是异常都会执行
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        UserContext.clear(); //  线程池复用，必须清，否则 userId 串到下一个请求，这和 TraceIdFilter 里 MDC.remove() 是同一个道理
    }

}

package com.dueflow.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;


/**
 * Servlet 规范，由 Tomcat 调用，拦截所有请求
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)  // 优先级最高，最先执行
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Trace-Id";
    public static final String MDC_KEY = "traceId";

    @Override                // 生成 traceId 塞 MDC
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        // 从请求头拿 traceId
        String traceId = request.getHeader(HEADER);
        if (traceId == null || traceId.isBlank() || traceId.length() > 64) {
            // 没有、空白、太长 → 自己生成一个
            traceId = UUID.randomUUID().toString().replace("-", "");
        }
        // 放进 MDC，后面的日志就能读到
        MDC.put(MDC_KEY, traceId);
        // 返回给前端，方便排查时对账
        response.setHeader(HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            // 线程池会复用线程，必须清掉，避免 traceId 串到下一个请求
            MDC.remove(MDC_KEY);
        }
    }
}

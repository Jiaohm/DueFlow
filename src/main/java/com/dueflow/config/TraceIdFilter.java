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
 * 【修改为】W4 新增：HTTP traceId。起到快递单号的作用。
 * 读 X-Trace-Id，没有就生成；写入 MDC，业务日志和 delay_tasks.trace_id 都用它。
 * 任务执行线程由 worker 从任务表回填 MDC，不依赖 HTTP 线程。
 * 每个交接点都要抄一遍：（一个业务跨四个线程）
 * HTTP 线程生成单号，写进数据库任务里
 * 调度线程从任务里读出单号，写到自己便签上
 * 发消息时把单号塞进消息
 * worker 收到消息，取出单号，写到自己便签上
 */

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

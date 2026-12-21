package com.storeplanning.invplan.testsupport;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 测试入口 session/expire 的 PURGED 模式：在 Spring Session 提交会话之后（本过滤器在最外层）再从 Redis 删除会话，
 * 等同 Redis 已按保留期清除；浏览器原 Cookie 不动。
 */
@Configuration
public class SessionPurgeFilter {
    static final String ATTR = "invplan.test.purgeSessionId";

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> sessionPurge(SessionRepository<? extends Session> sessions) {
        OncePerRequestFilter f = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                try {
                    chain.doFilter(request, response);
                } finally {
                    Object id = request.getAttribute(ATTR);
                    if (id instanceof String s) {
                        sessions.deleteById(s);
                    }
                }
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> reg = new FilterRegistrationBean<>(f);
        reg.addUrlPatterns("/api/test-support/session/expire");
        reg.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return reg;
    }
}

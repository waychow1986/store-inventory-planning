package com.storeplanning.invplan.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.storeplanning.invplan.common.ErrorBody;
import com.storeplanning.invplan.common.Messages;
import com.storeplanning.invplan.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import org.springframework.http.MediaType;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 登录与“连续 2 小时没有操作”判定（运行在 Spring Session 过滤器之后）。
 * 没有会话 Cookie → 401 UNAUTHENTICATED；带 Cookie 但会话不存在或已无操作超时 → 401 SESSION_EXPIRED（并清除 Cookie）。
 * 带 X-Background-Refresh: 1 的请求不计为操作。
 */
public class SessionAuthFilter extends OncePerRequestFilter {
    private final Clock clock;
    private final Duration idle;
    private final ObjectMapper mapper;
    private final CookieSerializer cookieSerializer;

    public SessionAuthFilter(Clock clock, AppProperties props, ObjectMapper mapper, CookieSerializer cookieSerializer) {
        this.clock = clock;
        this.idle = Duration.ofMinutes(props.sessionIdleMinutes());
        this.mapper = mapper;
        this.cookieSerializer = cookieSerializer;
    }

    static boolean requiresLogin(String path) {
        if (!path.startsWith("/api/")) {
            return false;
        }
        return !(path.equals("/api/auth/login") || path.equals("/api/auth/csrf")
                || path.startsWith("/api/admin/") || path.startsWith("/api/test-support/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!requiresLogin(path)) {
            chain.doFilter(request, response);
            return;
        }
        HttpSession session = request.getSession(false);
        CurrentPlanner planner = session == null ? null : (CurrentPlanner) session.getAttribute(SessionKeys.PLANNER);
        long now = clock.millis();
        if (planner != null) {
            Long last = (Long) session.getAttribute(SessionKeys.LAST_ACTIVITY);
            if (SessionActivity.idleExpired(last, now, idle)) {
                session.invalidate();
                reject(request, response, "SESSION_EXPIRED", true);
                return;
            }
            if (!"1".equals(request.getHeader(SessionKeys.BACKGROUND_HEADER))) {
                session.setAttribute(SessionKeys.LAST_ACTIVITY, now);
            }
            request.setAttribute(SessionKeys.REQUEST_ATTR, planner);
            chain.doFilter(request, response);
            return;
        }
        String code = SessionActivity.classifyMissingSession(hasSessionCookie(request));
        reject(request, response, code, "SESSION_EXPIRED".equals(code));
    }

    static boolean hasSessionCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return false;
        }
        for (Cookie c : cookies) {
            if (SessionKeys.COOKIE.equals(c.getName()) && c.getValue() != null && !c.getValue().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, String code, boolean clearCookie) throws IOException {
        if (clearCookie) {
            cookieSerializer.writeCookieValue(new CookieSerializer.CookieValue(request, response, ""));
        }
        response.setStatus(401);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        String msg = "SESSION_EXPIRED".equals(code) ? Messages.SESSION_EXPIRED : Messages.UNAUTHENTICATED;
        mapper.writeValue(response.getOutputStream(), ErrorBody.of(code, msg));
    }
}

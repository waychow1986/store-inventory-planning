package com.storeplanning.invplan.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.storeplanning.invplan.common.ErrorBody;
import com.storeplanning.invplan.config.AppProperties;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.session.web.http.CookieSerializer;

/** Spring Security 只负责 CSRF 与安全响应头；登录判定由 {@link SessionAuthFilter} 完成。 */
@Configuration
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, Clock clock, AppProperties props, ObjectMapper mapper,
                                           CookieSerializer cookieSerializer) throws Exception {
        CookieCsrfTokenRepository repo = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repo.setCookiePath("/");
        CsrfTokenRequestAttributeHandler handler = new CsrfTokenRequestAttributeHandler();
        handler.setCsrfRequestAttributeName(null);
        http
                .csrf(c -> c.csrfTokenRepository(repo).csrfTokenRequestHandler(handler)
                        .ignoringRequestMatchers("/api/admin/**", "/api/test-support/**"))
                .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                .formLogin(f -> f.disable())
                .httpBasic(b -> b.disable())
                .logout(l -> l.disable())
                .anonymous(a -> a.disable())
                .requestCache(r -> r.requestCache(new NullRequestCache()))
                .securityContext(s -> s.securityContextRepository(new NullSecurityContextRepository()))
                .sessionManagement(s -> s.disable())
                .exceptionHandling(e -> e.accessDeniedHandler((req, res, ex) -> {
                    res.setStatus(403);
                    res.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    res.setCharacterEncoding("UTF-8");
                    mapper.writeValue(res.getOutputStream(), ErrorBody.of("CSRF_REJECTED", "页面已过期，请刷新后重试"));
                }))
                .addFilterBefore(new SessionAuthFilter(clock, props, mapper, cookieSerializer), CsrfFilter.class);
        return http.build();
    }
}

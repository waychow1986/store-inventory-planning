package com.storeplanning.invplan.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;

@Configuration
public class SessionCookieConfig {
    @Bean
    public CookieSerializer cookieSerializer() {
        DefaultCookieSerializer s = new DefaultCookieSerializer();
        s.setCookieName(SessionKeys.COOKIE);
        s.setCookiePath("/");
        s.setUseHttpOnlyCookie(true);
        s.setSameSite("Lax");
        return s;
    }
}

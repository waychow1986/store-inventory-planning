package com.storeplanning.invplan.auth;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class AuthUnitTest {

    @Test
    void tokenCompareMatchesOnlyIdenticalTokens() {
        String token = "a".repeat(40);
        assertThat(TokenCompare.matches(token, token)).isTrue();
        assertThat(TokenCompare.matches("a".repeat(39), token)).isFalse();
        assertThat(TokenCompare.matches("a".repeat(41), token)).isFalse();
        assertThat(TokenCompare.matches("", token)).isFalse();
        assertThat(TokenCompare.matches(null, token)).isFalse();
        assertThat(TokenCompare.matches(token, "")).isFalse();
        assertThat(TokenCompare.matches("", "")).isFalse();
    }

    @Test
    void idleForMoreThanTwoHoursExpires() {
        Duration idle = Duration.ofHours(2);
        long now = 10_000_000_000L;
        assertThat(SessionActivity.idleExpired(now - Duration.ofMinutes(119).toMillis(), now, idle)).isFalse();
        assertThat(SessionActivity.idleExpired(now - Duration.ofHours(2).toMillis(), now, idle)).isFalse();
        assertThat(SessionActivity.idleExpired(now - Duration.ofMinutes(121).toMillis(), now, idle)).isTrue();
        assertThat(SessionActivity.idleExpired(null, now, idle)).isTrue();
    }

    @Test
    void cookieWithoutSessionMeansExpired() {
        assertThat(SessionActivity.classifyMissingSession(true)).isEqualTo("SESSION_EXPIRED");
        assertThat(SessionActivity.classifyMissingSession(false)).isEqualTo("UNAUTHENTICATED");
        MockHttpServletRequest r = new MockHttpServletRequest();
        assertThat(SessionAuthFilter.hasSessionCookie(r)).isFalse();
        r.setCookies(new Cookie("SESSION", "abc"));
        assertThat(SessionAuthFilter.hasSessionCookie(r)).isTrue();
    }

    @Test
    void publicPathsDoNotRequireLogin() {
        assertThat(SessionAuthFilter.requiresLogin("/api/auth/login")).isFalse();
        assertThat(SessionAuthFilter.requiresLogin("/api/auth/csrf")).isFalse();
        assertThat(SessionAuthFilter.requiresLogin("/api/admin/planners/x")).isFalse();
        assertThat(SessionAuthFilter.requiresLogin("/api/test-support/calc-hold")).isFalse();
        assertThat(SessionAuthFilter.requiresLogin("/actuator/health")).isFalse();
        assertThat(SessionAuthFilter.requiresLogin("/api/auth/me")).isTrue();
        assertThat(SessionAuthFilter.requiresLogin("/api/exports/x/file")).isTrue();
        assertThat(SessionAuthFilter.requiresLogin("/api/params")).isTrue();
    }
}

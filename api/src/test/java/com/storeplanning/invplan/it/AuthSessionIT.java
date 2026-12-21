package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.storeplanning.invplan.auth.SessionKeys;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;

class AuthSessionIT extends IntegrationTestBase {
    @Autowired
    StringRedisTemplate redis;

    @Autowired
    @SuppressWarnings("rawtypes")
    SessionRepository sessions;

    private String sessionId(HttpTestClient c) {
        return new String(Base64.getDecoder().decode(c.cookie("SESSION")), StandardCharsets.UTF_8);
    }

    @Test
    void loginRequiredAndWrongPasswordUsesSameMessage() {
        HttpTestClient anon = admin();
        assertThat(anon.get("/api/auth/me").code()).isEqualTo("UNAUTHENTICATED");
        planner("it-auth-a", "集成计划员甲");
        HttpTestClient c = admin();
        HttpTestClient.Res wrong = c.login("it-auth-a", "wrong-password");
        HttpTestClient.Res unknown = c.login("no-such-user", "wrong-password");
        assertThat(wrong.status()).isEqualTo(401);
        assertThat(wrong.json().get("message").asText()).isEqualTo("账号或密码错误，请重新输入");
        assertThat(unknown.json().get("message").asText()).isEqualTo(wrong.json().get("message").asText());
        assertThat(c.login("", "").code()).isEqualTo("CREDENTIALS_REQUIRED");
    }

    /** 评审意见：接口契约的机读版本经 GET /api/openapi.yaml 可读，需登录。 */
    @Test
    void openApiDocumentRequiresLogin() {
        assertThat(admin().get("/api/openapi.yaml").code()).isEqualTo("UNAUTHENTICATED");
        HttpTestClient c = planner("it-auth-a", "集成计划员甲");
        HttpTestClient.Res r = c.get("/api/openapi.yaml");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.headers().firstValue("Content-Type").orElse("")).startsWith("application/yaml");
        String text = new String(r.bytes(), StandardCharsets.UTF_8);
        assertThat(text).startsWith("openapi: 3.").contains("/api/suggestions/{id}/adjustment:").contains("/api/openapi.yaml:");
    }

    @Test
    void logoutThenRequestIsUnauthenticatedNotExpired() {
        HttpTestClient c = planner("it-auth-a", "集成计划员甲");
        assertThat(c.get("/api/auth/me").status()).isEqualTo(200);
        assertThat(c.post("/api/auth/logout", Map.of()).status()).isEqualTo(204);
        assertThat(c.get("/api/auth/me").code()).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void idleMoreThanTwoHoursExpires() {
        HttpTestClient c = planner("it-auth-a", "集成计划员甲");
        Session s = sessions.findById(sessionId(c));
        s.setAttribute(SessionKeys.LAST_ACTIVITY, System.currentTimeMillis() - (121L * 60 * 1000));
        sessions.save(s);
        HttpTestClient.Res r = c.get("/api/auth/me");
        assertThat(r.status()).isEqualTo(401);
        assertThat(r.code()).isEqualTo("SESSION_EXPIRED");
        assertThat(r.json().get("message").asText()).isEqualTo("登录已过期，请重新登录");
        assertThat(c.get("/api/auth/me").code()).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void backgroundRefreshDoesNotCountAsActivity() {
        HttpTestClient c = planner("it-auth-a", "集成计划员甲");
        Session s = sessions.findById(sessionId(c));
        long old = System.currentTimeMillis() - 60_000;
        s.setAttribute(SessionKeys.LAST_ACTIVITY, old);
        sessions.save(s);
        assertThat(c.get("/api/auth/me", Map.of("X-Background-Refresh", "1")).status()).isEqualTo(200);
        Session after = sessions.findById(sessionId(c));
        assertThat((Long) after.getAttribute(SessionKeys.LAST_ACTIVITY)).isEqualTo(old);
        assertThat(c.get("/api/auth/me").status()).isEqualTo(200);
        Session after2 = sessions.findById(sessionId(c));
        assertThat((Long) after2.getAttribute(SessionKeys.LAST_ACTIVITY)).isGreaterThan(old);
    }

    @Test
    void sessionPurgedFromRedisIsReportedAsExpired() {
        HttpTestClient c = planner("it-auth-a", "集成计划员甲");
        sessions.deleteById(sessionId(c));
        assertThat(c.get("/api/params/summary").code()).isEqualTo("SESSION_EXPIRED");
    }

    @Test
    void adminEndpointRequiresToken() {
        HttpTestClient c = admin();
        HttpTestClient.Res r = c.write("PUT", "/api/admin/planners/it-x", Map.of("displayName", "x", "password", "12345678"),
                Map.of("Authorization", "Bearer wrong"));
        assertThat(r.status()).isEqualTo(401);
        assertThat(redis.hasKey("never")).isFalse();
    }
}

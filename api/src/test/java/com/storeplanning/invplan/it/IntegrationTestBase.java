package com.storeplanning.invplan.it;

import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("integration")
@Import(IntegrationTestConfig.class)
public abstract class IntegrationTestBase {
    protected static final String PASSWORD = "It-Planner-Pass-2026";

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbc;

    protected HttpTestClient admin() {
        return new HttpTestClient(port);
    }

    /** 建（或更新）一个计划员账号并登录，返回已登录的客户端。 */
    protected HttpTestClient planner(String loginName, String displayName) {
        HttpTestClient c = new HttpTestClient(port);
        HttpTestClient.Res r = c.write("PUT", "/api/admin/planners/" + loginName,
                Map.of("displayName", displayName, "password", PASSWORD),
                Map.of("Authorization", "Bearer " + System.getenv("AIDH_SECRET_ADMIN_API_TOKEN")));
        if (r.status() != 200) {
            throw new IllegalStateException("建账号失败：" + r.status());
        }
        HttpTestClient.Res l = c.login(loginName, PASSWORD);
        if (l.status() != 200) {
            throw new IllegalStateException("登录失败：" + l.status());
        }
        return c;
    }

    protected int currentVersion() {
        Integer v = jdbc.queryForObject("SELECT current_version FROM param_head WHERE id = 1", Integer.class);
        return v == null ? 0 : v;
    }
}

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

    /** 单条影响预览（不保存）。 */
    protected HttpTestClient.Res preview(HttpTestClient c, String store, String product, Object body) {
        return c.post("/api/params/" + store + "/" + product + "/impact-preview", body);
    }

    protected HttpTestClient.Res confirm(HttpTestClient c, String previewId) {
        return c.post("/api/param-previews/" + previewId + "/confirmation", Map.of());
    }

    /**
     * 单条保存 = 影响预览 + 确认（Feature 002 计划第 14 节）。预览出错或没有改动时返回预览的响应（含 changed=false），
     * 否则返回确认的响应（versionBefore、versionAfter、item）。
     */
    protected HttpTestClient.Res saveParam(HttpTestClient c, String store, String product, Object body) {
        HttpTestClient.Res r = preview(c, store, product, body);
        if (r.status() != 200 || !r.json().get("changed").asBoolean()) {
            return r;
        }
        return confirm(c, r.json().get("preview").get("previewId").asText());
    }

    /** 上传导入文件；校验通过且有改动（PENDING_CONFIRM）时确认，返回确认的响应；否则返回上传的响应。 */
    protected HttpTestClient.Res importAndConfirm(HttpTestClient c, String fileName, byte[] content) {
        HttpTestClient.Res r = c.multipart("/api/param-imports", "file", fileName, content);
        if (r.status() != 200 || !"PENDING_CONFIRM".equals(r.json().get("status").asText())) {
            return r;
        }
        return confirm(c, r.json().get("preview").get("previewId").asText());
    }

    protected HttpTestClient.Res testSwitch(String path, Map<String, Object> body) {
        return admin().write("PUT", "/api/test-support/" + path, body,
                Map.of("X-Test-Support-Token", System.getenv("AIDH_SECRET_TEST_SUPPORT_TOKEN")));
    }

    /** 某个门店商品的现值指纹（判断参数是否改变）。 */
    protected String paramOf(String store, String product) {
        return jdbc.query("SELECT CONCAT(safety_days, '/', cycle_days, '/', moq) FROM param_current WHERE store_code = ? AND product_code = ?",
                rs -> rs.next() ? rs.getString(1) : "missing", store, product);
    }

    /** 确保有一个成功批次（最近成功批次）并返回其批次号。 */
    protected String ensureSuccessfulBatch(HttpTestClient c) throws InterruptedException {
        BatchSupport.awaitNoActive(jdbc);
        String no = BatchSupport.trigger(c);
        BatchSupport.awaitStatus(jdbc, no, "SUCCEEDED", 30_000);
        return no;
    }

    protected int currentVersion() {
        Integer v = jdbc.queryForObject("SELECT current_version FROM param_head WHERE id = 1", Integer.class);
        return v == null ? 0 : v;
    }
}

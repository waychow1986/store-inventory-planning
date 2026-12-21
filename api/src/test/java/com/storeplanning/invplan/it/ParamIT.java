package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class ParamIT extends IntegrationTestBase {

    private Integer count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void seedDataHas300StoreProductsAnd4Missing() {
        HttpTestClient c = planner("it-param-a", "集成计划员甲");
        JsonNode s = c.get("/api/params/summary").json();
        assertThat(s.get("totalCount").asInt()).isEqualTo(300);
        assertThat(s.get("missingCount").asInt()).isEqualTo(4);
        JsonNode missing = c.get("/api/params?paramStatus=MISSING").json();
        assertThat(missing.get("total").asInt()).isEqualTo(4);
        assertThat(count("SELECT COUNT(DISTINCT store_code, product_code) FROM demand_forecast")).isEqualTo(300);
    }

    @Test
    void savingCreatesVersionAndHistory() {
        HttpTestClient c = planner("it-param-a", "集成计划员甲");
        int before = currentVersion();
        HttpTestClient.Res r = saveParam(c, "S002", "P005", Map.of("safetyDays", 20, "cycleDays", 9, "moq", 7));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json().get("versionAfter").asInt()).isEqualTo(before + 1);
        assertThat(r.json().get("item").get("updatedByName").asText()).isEqualTo("集成计划员甲");
        JsonNode h = c.get("/api/params/S002/P005/history").json();
        assertThat(h.get(0).get("changedByName").asText()).isEqualTo("集成计划员甲");
        assertThat(h.get(0).get("versionNo").asInt()).isEqualTo(before + 1);
        assertThat(h.get(0).get("after").get("safetyDays").asInt()).isEqualTo(20);
        assertThat(h.get(0).get("before")).isNotNull();

        HttpTestClient.Res same = preview(c, "S002", "P005", Map.of("safetyDays", 20, "cycleDays", 9, "moq", 7));
        assertThat(same.json().get("changed").asBoolean()).isFalse();
        assertThat(currentVersion()).isEqualTo(before + 1);
        assertThat(c.get("/api/params/S002/P005/history").json().size()).isEqualTo(h.size());
    }

    @Test
    void invalidSaveChangesNothing() {
        HttpTestClient c = planner("it-param-a", "集成计划员甲");
        int before = currentVersion();
        int hist = count("SELECT COUNT(*) FROM param_revision WHERE store_code='S001' AND product_code='P001'");
        HttpTestClient.Res r = preview(c, "S001", "P001", Map.of("safetyDays", 61, "cycleDays", 0, "moq", -1));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.json().get("fieldErrors").size()).isEqualTo(3);
        assertThat(currentVersion()).isEqualTo(before);
        assertThat(count("SELECT COUNT(*) FROM param_revision WHERE store_code='S001' AND product_code='P001'")).isEqualTo(hist);
        assertThat(preview(c, "S999", "P001", Map.of("safetyDays", 1, "cycleDays", 1, "moq", 1)).status()).isEqualTo(404);
    }

    /** 评审意见：超出 double 范围的数字与超出 double 精度的小数，按字段错误返回，不当作整数保存。 */
    @Test
    void hugeAndHighPrecisionNumbersAreFieldErrors() {
        HttpTestClient c = planner("it-param-a", "集成计划员甲");
        int before = currentVersion();
        int hist = count("SELECT COUNT(*) FROM param_revision WHERE store_code='S001' AND product_code='P001'");

        HttpTestClient.Res huge = preview(c, "S001", "P001", "{\"safetyDays\": 1e400, \"cycleDays\": 7, \"moq\": 1e400}");
        assertThat(huge.status()).isEqualTo(400);
        assertThat(huge.code()).isEqualTo("VALIDATION_FAILED");
        assertThat(huge.json().get("fieldErrors")).extracting(f -> f.get("field").asText() + ":" + f.get("code").asText())
                .containsExactly("safetyDays:OUT_OF_RANGE", "moq:OUT_OF_RANGE");

        HttpTestClient.Res precise = preview(c, "S001", "P001",
                "{\"safetyDays\": 7.0000000000000001, \"cycleDays\": 7, \"moq\": 0}");
        assertThat(precise.status()).isEqualTo(400);
        assertThat(precise.json().get("fieldErrors")).extracting(f -> f.get("field").asText() + ":" + f.get("code").asText())
                .containsExactly("safetyDays:NOT_INTEGER");

        assertThat(currentVersion()).isEqualTo(before);
        assertThat(count("SELECT COUNT(*) FROM param_revision WHERE store_code='S001' AND product_code='P001'")).isEqualTo(hist);
    }

    @Test
    void creatingMissingParamShowsEmptyBefore() {
        HttpTestClient c = planner("it-param-a", "集成计划员甲");
        jdbc.update("DELETE FROM param_current WHERE store_code='S004' AND product_code='P030'");
        HttpTestClient.Res r = saveParam(c, "S004", "P030", Map.of("safetyDays", 3, "cycleDays", 3, "moq", 0));
        assertThat(r.status()).isEqualTo(200);
        JsonNode h = c.get("/api/params/S004/P030/history").json();
        assertThat(h.get(0).get("before").isNull()).isTrue();
    }

    /** 并发保存改为并发确认各自的预览（同一基准版本）：只有一份成功，其余 409 PARAM_VERSION_CHANGED（Feature 002 计划第 14 节）。 */
    @Test
    void concurrentSavesAreSerialized() throws Exception {
        HttpTestClient a = planner("it-param-a", "集成计划员甲");
        HttpTestClient b = planner("it-param-b", "集成计划员乙");
        int before = currentVersion();
        List<String[]> previews = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            HttpTestClient c = i % 2 == 0 ? a : b;
            HttpTestClient.Res p = preview(c, "S006", "P006", Map.of("safetyDays", 30 + i, "cycleDays", 5, "moq", 5));
            assertThat(p.json().get("preview").get("baseVersion").asInt()).isEqualTo(before);
            previews.add(new String[] {String.valueOf(i), p.json().get("preview").get("previewId").asText()});
        }
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<HttpTestClient.Res>> fs = new ArrayList<>();
        for (String[] pv : previews) {
            HttpTestClient c = Integer.parseInt(pv[0]) % 2 == 0 ? a : b;
            fs.add(pool.submit(() -> confirm(c, pv[1])));
        }
        int ok = 0;
        int conflicts = 0;
        for (Future<HttpTestClient.Res> f : fs) {
            HttpTestClient.Res r = f.get();
            if (r.status() == 200) {
                ok++;
            } else {
                assertThat(r.status()).isEqualTo(409);
                assertThat(r.code()).isEqualTo("PARAM_VERSION_CHANGED");
                conflicts++;
            }
        }
        pool.shutdown();
        assertThat(ok).isEqualTo(1);
        assertThat(conflicts).isEqualTo(7);
        assertThat(currentVersion()).isEqualTo(before + 1);
        assertThat(count("SELECT COUNT(DISTINCT version_no) FROM param_version WHERE version_no > ?", before)).isEqualTo(1);
    }

    @Test
    void unknownQueryParamIsRejected() {
        HttpTestClient c = planner("it-param-a", "集成计划员甲");
        HttpTestClient.Res r = c.get("/api/params?storeCode=S999");
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.json().get("param").asText()).isEqualTo("storeCode");
        assertThat(c.get("/api/params?bogus=1").json().get("param").asText()).isEqualTo("bogus");
    }
}

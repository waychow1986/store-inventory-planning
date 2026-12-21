package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** 单条影响预览、确认与取消（Feature 002：AC1、AC2、AC4、AC6、AC7、AC16、AC17、AC-101、AC-107、AC-108）。 */
class ImpactPreviewIT extends IntegrationTestBase {

    private String snapshot() {
        return String.join("|",
                jdbc.queryForObject("SELECT CONCAT(COUNT(*), ':', COALESCE(MAX(version_no), 0)) FROM param_version", String.class),
                jdbc.queryForObject("SELECT COUNT(*) FROM param_revision", String.class),
                jdbc.queryForObject("SELECT current_version FROM param_head", String.class),
                String.valueOf(jdbc.queryForList("SELECT CONCAT(store_code, product_code, safety_days, '/', cycle_days, '/', moq, '/', last_version_no)"
                        + " FROM param_current ORDER BY 1", String.class).hashCode()),
                jdbc.queryForObject("SELECT COUNT(*) FROM calc_batch", String.class),
                String.valueOf(jdbc.queryForList("SELECT CONCAT(id, status, suggested_qty, COALESCE(confirmed_qty, -1), COALESCE(adjusted_qty, -1))"
                        + " FROM suggestion ORDER BY id", String.class).hashCode()));
    }

    @Test
    void previewAndCancelChangeNothing() throws Exception {
        HttpTestClient a = planner("it-pv-a", "预览计划员甲");
        ensureSuccessfulBatch(a);
        String before = snapshot();
        HttpTestClient.Res r = preview(a, "S003", "P003", Map.of("safetyDays", 9, "cycleDays", 6, "moq", 4));
        assertThat(r.status()).isEqualTo(200);
        JsonNode p = r.json().get("preview");
        assertThat(r.json().get("changed").asBoolean()).isTrue();
        assertThat(p.get("item").get("storeCode").asText()).isEqualTo("S003");
        assertThat(p.get("compareBatch").get("batchNo").asText()).isNotEmpty();
        assertThat(p.get("timing").get("nextVersion").asInt()).isEqualTo(currentVersion() + 1);
        assertThat(snapshot()).isEqualTo(before);

        // 改前 = 该批建议补货量；差值 = 改后 − 改前（AC6）
        JsonNode item = p.get("item");
        Integer batchQty = jdbc.queryForObject("SELECT s.suggested_qty FROM suggestion s JOIN calc_batch b ON b.id = s.batch_id"
                + " WHERE b.batch_no = ? AND s.store_code = 'S003' AND s.product_code = 'P003'", Integer.class,
                p.get("compareBatch").get("batchNo").asText());
        assertThat(item.get("qtyBefore").asInt()).isEqualTo(batchQty);
        assertThat(item.get("qtyDiff").asInt()).isEqualTo(item.get("qtyAfter").asInt() - batchQty);
        assertThat(p.get("impact").get("changedCount").asInt()).isEqualTo(item.get("qtyChanged").asBoolean() ? 1 : 0);

        HttpTestClient.Res cancel = a.post("/api/param-previews/" + p.get("previewId").asText() + "/cancellation", Map.of());
        assertThat(cancel.status()).isEqualTo(200);
        assertThat(cancel.json().get("status").asText()).isEqualTo("CANCELLED");
        assertThat(snapshot()).isEqualTo(before);
        assertThat(confirm(a, p.get("previewId").asText()).code()).isEqualTo("PREVIEW_CANCELLED");
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void confirmOnceOwnerOnlyAndVersionCheck() {
        HttpTestClient a = planner("it-pv-a", "预览计划员甲");
        HttpTestClient b = planner("it-pv-b", "预览计划员乙");
        int v0 = currentVersion();
        String id = preview(a, "S003", "P004", Map.of("safetyDays", 11, "cycleDays", 5, "moq", 3)).json().get("preview").get("previewId").asText();

        // 别人、同一账号的另一次登录（另一会话）都不能确认或取消（AC-108、A-9）
        assertThat(confirm(b, id).code()).isEqualTo("PREVIEW_NOT_FOUND");
        assertThat(b.post("/api/param-previews/" + id + "/cancellation", Map.of()).code()).isEqualTo("PREVIEW_NOT_FOUND");
        HttpTestClient a2 = new HttpTestClient(port);
        a2.login("it-pv-a", PASSWORD);
        assertThat(confirm(a2, id).code()).isEqualTo("PREVIEW_NOT_FOUND");
        assertThat(a2.get("/api/param-previews/" + id + "/items").code()).isEqualTo("PREVIEW_NOT_FOUND");
        assertThat(currentVersion()).isEqualTo(v0);

        // 确认一次版本加 1、历史一条；重复确认返回同一结果（AC4、AC-107）
        int hist = jdbc.queryForObject("SELECT COUNT(*) FROM param_revision WHERE store_code='S003' AND product_code='P004'", Integer.class);
        HttpTestClient.Res first = confirm(a, id);
        assertThat(first.status()).isEqualTo(200);
        assertThat(first.json().get("versionBefore").asInt()).isEqualTo(v0);
        assertThat(first.json().get("versionAfter").asInt()).isEqualTo(v0 + 1);
        assertThat(first.json().get("duplicate").asBoolean()).isFalse();
        assertThat(first.json().get("timing").get("currentVersion").asInt()).isEqualTo(v0 + 1);
        assertThat(first.json().get("timing").get("nextVersion").isNull()).isTrue();
        HttpTestClient.Res second = confirm(a, id);
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.json().get("duplicate").asBoolean()).isTrue();
        assertThat(second.json().get("versionAfter").asInt()).isEqualTo(v0 + 1);
        assertThat(currentVersion()).isEqualTo(v0 + 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM param_revision WHERE store_code='S003' AND product_code='P004'", Integer.class))
                .isEqualTo(hist + 1);
        assertThat(paramOf("S003", "P004")).isEqualTo("11/5/3");
        assertThat(a.post("/api/param-previews/" + id + "/cancellation", Map.of()).code()).isEqualTo("PREVIEW_CONFIRMED");

        // 甲预览后乙保存：甲确认 409，甲的值没有生效（AC17）
        String stale = preview(a, "S003", "P004", Map.of("safetyDays", 12, "cycleDays", 5, "moq", 3)).json().get("preview").get("previewId").asText();
        assertThat(saveParam(b, "S003", "P005", Map.of("safetyDays", 13, "cycleDays", 6, "moq", 2)).status()).isEqualTo(200);
        HttpTestClient.Res conflict = confirm(a, stale);
        assertThat(conflict.status()).isEqualTo(409);
        assertThat(conflict.code()).isEqualTo("PARAM_VERSION_CHANGED");
        assertThat(conflict.json().get("message").asText()).isEqualTo("参数已被他人修改，请重新查看影响后再保存");
        assertThat(conflict.json().get("previewVersion").asInt()).isEqualTo(v0 + 1);
        assertThat(conflict.json().get("currentVersion").asInt()).isEqualTo(v0 + 2);
        assertThat(paramOf("S003", "P004")).isEqualTo("11/5/3");
        assertThat(currentVersion()).isEqualTo(v0 + 2);
        // 重新提交得到新的预览，基于最新版本
        assertThat(preview(a, "S003", "P004", Map.of("safetyDays", 12, "cycleDays", 5, "moq", 3)).json().get("preview").get("baseVersion").asInt())
                .isEqualTo(v0 + 2);
    }

    @Test
    void estimateMatchesNewBatch() throws Exception {
        HttpTestClient a = planner("it-pv-a", "预览计划员甲");
        ensureSuccessfulBatch(a);
        JsonNode p = preview(a, "S005", "P007", Map.of("safetyDays", 17, "cycleDays", 11, "moq", 9)).json().get("preview");
        int estimated = p.get("item").get("qtyAfter").asInt();
        int estimatedStock = p.get("item").get("suggestedStockAfter").asInt();
        assertThat(confirm(a, p.get("previewId").asText()).status()).isEqualTo(200);
        String no = ensureSuccessfulBatch(a);
        Map<String, Object> s = jdbc.queryForMap("SELECT s.suggested_qty, s.suggested_stock FROM suggestion s JOIN calc_batch b ON b.id = s.batch_id"
                + " WHERE b.batch_no = ? AND s.store_code = 'S005' AND s.product_code = 'P007'", no);
        assertThat(((Number) s.get("suggested_qty")).intValue()).isEqualTo(estimated);
        assertThat(((Number) s.get("suggested_stock")).intValue()).isEqualTo(estimatedStock);
    }

    @Test
    void noSuccessfulBatchStillListsAndCanSave() throws Exception {
        HttpTestClient a = planner("it-pv-a", "预览计划员甲");
        HttpTestClient b = planner("it-pv-b", "预览计划员乙");
        ensureSuccessfulBatch(a);
        // 开关只影响该计划员
        assertThat(testSwitch("no-successful-batch", Map.of("loginName", "it-pv-b", "enabled", true)).status()).isEqualTo(204);
        try {
            JsonNode pb = preview(b, "S004", "P004", Map.of("safetyDays", 8, "cycleDays", 4, "moq", 2)).json().get("preview");
            assertThat(pb.get("compareBatch").isNull()).isTrue();
            assertThat(pb.get("impact").isNull()).isTrue();
            assertThat(pb.get("item").get("qtyAfter").isNull()).isTrue();
            assertThat(pb.get("item").get("storeName").asText()).isNotEmpty();
            JsonNode pa = preview(a, "S004", "P004", Map.of("safetyDays", 8, "cycleDays", 4, "moq", 2)).json().get("preview");
            assertThat(pa.get("compareBatch").isNull()).isFalse();
            int v = currentVersion();
            assertThat(confirm(b, pb.get("previewId").asText()).json().get("versionAfter").asInt()).isEqualTo(v + 1);
        } finally {
            testSwitch("no-successful-batch", Map.of("loginName", "it-pv-b", "enabled", false));
        }

        // 库中真实没有成功批次时
        List<Long> succeeded = jdbc.queryForList("SELECT id FROM calc_batch WHERE status = 'SUCCEEDED'", Long.class);
        jdbc.update("UPDATE calc_batch SET status = 'FAILED' WHERE status = 'SUCCEEDED'");
        try {
            JsonNode p = preview(a, "S004", "P005", Map.of("safetyDays", 8, "cycleDays", 4, "moq", 2)).json().get("preview");
            assertThat(p.get("compareBatch").isNull()).isTrue();
            assertThat(p.get("item").get("inBatch").asBoolean()).isFalse();
            int v = currentVersion();
            assertThat(confirm(a, p.get("previewId").asText()).json().get("versionAfter").asInt()).isEqualTo(v + 1);
        } finally {
            for (Long id : succeeded) {
                jdbc.update("UPDATE calc_batch SET status = 'SUCCEEDED' WHERE id = ?", id);
            }
        }
    }

    @Test
    void estimateFailureWritesNothing() {
        HttpTestClient b = planner("it-pv-b", "预览计划员乙");
        int previews = jdbc.queryForObject("SELECT COUNT(*) FROM param_preview", Integer.class);
        int v = currentVersion();
        assertThat(testSwitch("impact-estimate-failure", Map.of("loginName", "it-pv-b", "failing", true)).status()).isEqualTo(204);
        try {
            HttpTestClient.Res r = preview(b, "S004", "P006", Map.of("safetyDays", 8, "cycleDays", 4, "moq", 2));
            assertThat(r.status()).isEqualTo(503);
            assertThat(r.code()).isEqualTo("IMPACT_ESTIMATE_FAILED");
            assertThat(r.json().get("message").asText()).isEqualTo("暂时无法估算这次修改的影响，参数没有保存");
        } finally {
            testSwitch("impact-estimate-failure", Map.of("loginName", "it-pv-b", "failing", false));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM param_preview", Integer.class)).isEqualTo(previews);
        assertThat(currentVersion()).isEqualTo(v);
        assertThat(testSwitch("impact-estimate-failure", Map.of("loginName", "nobody-here", "failing", true)).status()).isEqualTo(400);
    }

    @Test
    void scheduleUnavailableSwitchAndNoChange() {
        HttpTestClient b = planner("it-pv-b", "预览计划员乙");
        testSwitch("schedule-unavailable", Map.of("loginName", "it-pv-b", "unavailable", true));
        try {
            JsonNode t = preview(b, "S004", "P007", Map.of("safetyDays", 3, "cycleDays", 3, "moq", 3)).json().get("preview").get("timing");
            assertThat(t.get("schedule").get("available").asBoolean()).isFalse();
            assertThat(t.get("schedule").get("nextTriggerAt").isNull()).isTrue();
            assertThat(b.get("/api/schedule").json().get("registered").asBoolean()).isFalse();
        } finally {
            testSwitch("schedule-unavailable", Map.of("loginName", "it-pv-b", "unavailable", false));
        }
        String cur = paramOf("S004", "P008");
        String[] v = cur.split("/");
        HttpTestClient.Res same = preview(b, "S004", "P008",
                Map.of("safetyDays", Integer.parseInt(v[0]), "cycleDays", Integer.parseInt(v[1]), "moq", Integer.parseInt(v[2])));
        assertThat(same.json().get("changed").asBoolean()).isFalse();
        assertThat(same.json().get("preview").isNull()).isTrue();
    }

    /** 定时规则读取变慢时，确认不拖住批次创建（计划第 8 节；网络读取在事务与锁之外）。 */
    @Test
    void slowScheduleReadDoesNotBlockBatchCreation() throws Exception {
        HttpTestClient a = planner("it-pv-a", "预览计划员甲");
        BatchSupport.awaitNoActive(jdbc);
        String id = preview(a, "S004", "P009", Map.of("safetyDays", 21, "cycleDays", 7, "moq", 1)).json().get("preview").get("previewId").asText();
        IntegrationTestConfig.DelayableScheduleService.delayMs = 5_000;
        try {
            CompletableFuture<HttpTestClient.Res> confirming = CompletableFuture.supplyAsync(() -> confirm(a, id));
            Thread.sleep(500);
            long t0 = System.nanoTime();
            HttpTestClient.Res batch = a.post("/api/batches", Map.of());
            long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
            assertThat(batch.status()).isEqualTo(201);
            assertThat(ms).isLessThan(1_000);
            HttpTestClient.Res r = confirming.get(30, TimeUnit.SECONDS);
            assertThat(r.status()).isEqualTo(200);
            assertThat(r.json().get("timing").get("schedule")).isNotNull();
            BatchSupport.awaitStatus(jdbc, batch.json().get("batchNo").asText(), "SUCCEEDED", 30_000);
        } finally {
            IntegrationTestConfig.DelayableScheduleService.delayMs = 0;
        }
    }

    @Test
    void concurrentConfirmsOfTwoPreviewsOnlyOneSaves() throws Exception {
        HttpTestClient a = planner("it-pv-a", "预览计划员甲");
        HttpTestClient b = planner("it-pv-b", "预览计划员乙");
        int v = currentVersion();
        String pa = preview(a, "S005", "P001", Map.of("safetyDays", 31, "cycleDays", 7, "moq", 1)).json().get("preview").get("previewId").asText();
        String pb = preview(b, "S005", "P002", Map.of("safetyDays", 32, "cycleDays", 7, "moq", 1)).json().get("preview").get("previewId").asText();
        List<CompletableFuture<HttpTestClient.Res>> fs = new ArrayList<>();
        fs.add(CompletableFuture.supplyAsync(() -> confirm(a, pa)));
        fs.add(CompletableFuture.supplyAsync(() -> confirm(b, pb)));
        fs.add(CompletableFuture.supplyAsync(() -> confirm(a, pa)));
        List<Integer> statuses = new ArrayList<>();
        for (CompletableFuture<HttpTestClient.Res> f : fs) {
            statuses.add(f.get(30, TimeUnit.SECONDS).status());
        }
        assertThat(statuses).doesNotContain(500);
        assertThat(currentVersion()).isEqualTo(v + 1);
    }

    @Test
    void itemsQueryParamsAreValidated() {
        HttpTestClient a = planner("it-pv-a", "预览计划员甲");
        String id = preview(a, "S005", "P003", Map.of("safetyDays", 33, "cycleDays", 7, "moq", 1)).json().get("preview").get("previewId").asText();
        String base = "/api/param-previews/" + id + "/items";
        assertThat(a.get(base).json().get("total").asInt()).isEqualTo(1);
        assertThat(a.get(base + "?changedOnly=yes").json().get("param").asText()).isEqualTo("changedOnly");
        assertThat(a.get(base + "?changedOnly=yes").json().get("message").asText()).contains("false、true");
        assertThat(a.get(base + "?storeCode=S999").json().get("param").asText()).isEqualTo("storeCode");
        assertThat(a.get(base + "?storeCode=").json().get("param").asText()).isEqualTo("storeCode");
        assertThat(a.get(base + "?bogus=1").json().get("param").asText()).isEqualTo("bogus");
        assertThat(a.get(base + "?storeCode=S001").json().get("total").asInt()).isZero();
        assertThat(a.get("/api/param-previews/not-a-uuid/items").code()).isEqualTo("PREVIEW_NOT_FOUND");
    }
}

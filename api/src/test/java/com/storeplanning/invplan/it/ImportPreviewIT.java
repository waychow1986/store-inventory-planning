package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** 导入影响预览（Feature 002：AC3、AC4、AC5、AC17、AC-101、AC-102、AC-109；计划 5.3 并发）。 */
class ImportPreviewIT extends IntegrationTestBase {
    private static final String HEADER = "门店编码,商品编码,安全库存天数,补货周期,最小起订量\n";

    private static byte[] csv(String rows) {
        return (HEADER + rows).getBytes(StandardCharsets.UTF_8);
    }

    private String recentStatus(HttpTestClient c, long id) {
        for (JsonNode r : c.get("/api/param-imports?limit=50").json()) {
            if (r.get("id").asLong() == id) {
                return r.get("status").asText();
            }
        }
        return null;
    }

    private String rowsFor(int seed) {
        return "S008,P0" + (10 + seed % 10) + "," + (seed % 50) + ",7,3\n";
    }

    @Test
    void pendingThenConfirmAppliesWithHistory() throws Exception {
        HttpTestClient a = planner("it-ip-a", "导入预览甲");
        ensureSuccessfulBatch(a);
        int v = currentVersion();
        String cur = paramOf("S001", "P021");
        String[] cv = cur.split("/");
        // 两个门店的改动 + 一行与现值相同
        byte[] file = csv("S002,P021,22,7,2\nS001,P022,23,8,3\nS001,P021," + cv[0] + "," + cv[1] + "," + cv[2] + "\n");
        HttpTestClient.Res r = a.multipart("/api/param-imports", "file", "多门店.csv", file);
        JsonNode j = r.json();
        assertThat(j.get("status").asText()).isEqualTo("PENDING_CONFIRM");
        assertThat(j.get("estimateFailed").asBoolean()).isFalse();
        JsonNode p = j.get("preview");
        assertThat(p.get("revisionCount").asInt()).isEqualTo(2);
        assertThat(p.get("unchangedCount").asInt()).isEqualTo(1);
        assertThat(p.get("dataRowCount").asInt()).isEqualTo(3);
        assertThat(p.get("stores")).extracting(n -> n.get("code").asText()).containsExactly("S001", "S002");
        assertThat(p.get("products")).extracting(n -> n.get("code").asText()).containsExactly("P021", "P022");
        assertThat(p.get("impact").get("changedCount").asInt() + p.get("impact").get("unchangedQtyCount").asInt()).isEqualTo(2);
        assertThat(currentVersion()).isEqualTo(v);
        assertThat(paramOf("S002", "P021")).isNotEqualTo("22/7/2");
        long id = j.get("id").asLong();
        assertThat(recentStatus(a, id)).isEqualTo("PENDING_CONFIRM");

        // 明细：排序、按门店筛选、分页
        String items = "/api/param-previews/" + p.get("previewId").asText() + "/items";
        JsonNode all = a.get(items).json();
        assertThat(all.get("total").asInt()).isEqualTo(2);
        assertThat(all.get("items").get(0).get("storeCode").asText()).isEqualTo("S001");
        assertThat(all.get("items").get(0).get("rowNo").asInt()).isEqualTo(3);
        assertThat(a.get(items + "?storeCode=S002").json().get("items")).extracting(n -> n.get("storeCode").asText()).containsExactly("S002");
        assertThat(a.get(items + "?size=1&page=2").json().get("items").get(0).get("storeCode").asText()).isEqualTo("S002");
        int changed = p.get("impact").get("changedCount").asInt();
        assertThat(a.get(items + "?changedOnly=true").json().get("total").asInt()).isEqualTo(changed);

        HttpTestClient.Res c = confirm(a, p.get("previewId").asText());
        assertThat(c.status()).isEqualTo(200);
        assertThat(c.json().get("versionAfter").asInt()).isEqualTo(v + 1);
        assertThat(c.json().get("revisionCount").asInt()).isEqualTo(2);
        assertThat(recentStatus(a, id)).isEqualTo("APPLIED");
        assertThat(paramOf("S002", "P021")).isEqualTo("22/7/2");
        JsonNode h = a.get("/api/params/S001/P022/history").json().get(0);
        assertThat(h.get("importFileName").asText()).isEqualTo("多门店.csv");
        assertThat(h.get("importRowNo").asInt()).isEqualTo(3);
        assertThat(h.get("versionNo").asInt()).isEqualTo(v + 1);
        assertThat(confirm(a, p.get("previewId").asText()).json().get("duplicate").asBoolean()).isTrue();
        assertThat(currentVersion()).isEqualTo(v + 1);
    }

    @Test
    void cancelLeaveAndRejectionsKeepStatus() {
        HttpTestClient a = planner("it-ip-a", "导入预览甲");
        int v = currentVersion();
        JsonNode j = a.multipart("/api/param-imports", "file", "取消.csv", csv("S008,P001,41,7,3\n")).json();
        long id = j.get("id").asLong();
        HttpTestClient.Res cancel = a.post("/api/param-imports/" + id + "/cancellation", Map.of());
        assertThat(cancel.status()).isEqualTo(200);
        assertThat(cancel.json().get("status").asText()).isEqualTo("CANCELLED");
        assertThat(a.post("/api/param-imports/" + id + "/cancellation", Map.of()).status()).isEqualTo(200);
        assertThat(confirm(a, j.get("preview").get("previewId").asText()).code()).isEqualTo("PREVIEW_CANCELLED");
        assertThat(a.post("/api/param-imports/" + id + "/impact-preview", Map.of()).code()).isEqualTo("IMPORT_NOT_PENDING");
        assertThat(currentVersion()).isEqualTo(v);

        // 离开页面不发请求：记录保持“未确认，未生效”
        long left = a.multipart("/api/param-imports", "file", "离开.csv", csv("S008,P001,42,7,3\n")).json().get("id").asLong();
        assertThat(recentStatus(a, left)).isEqualTo("PENDING_CONFIRM");
        // 取消预览接口同样把导入记录改为已取消
        JsonNode j2 = a.multipart("/api/param-imports", "file", "取消2.csv", csv("S008,P001,43,7,3\n")).json();
        assertThat(a.post("/api/param-previews/" + j2.get("preview").get("previewId").asText() + "/cancellation", Map.of()).status()).isEqualTo(200);
        assertThat(recentStatus(a, j2.get("id").asLong())).isEqualTo("CANCELLED");

        // 别人不能取消或重新查看
        HttpTestClient b = planner("it-ip-b", "导入预览乙");
        assertThat(b.post("/api/param-imports/" + left + "/cancellation", Map.of()).code()).isEqualTo("IMPORT_NOT_FOUND");
        assertThat(b.post("/api/param-imports/" + left + "/impact-preview", Map.of()).code()).isEqualTo("IMPORT_NOT_FOUND");

        // 错误与没有改动的文件与现状相同，不出预览
        JsonNode bad = a.multipart("/api/param-imports", "file", "错.csv", csv("S008,P001,99,7,3\n")).json();
        assertThat(bad.get("status").asText()).isEqualTo("REJECTED");
        assertThat(bad.get("preview").isNull()).isTrue();
        String[] cur = paramOf("S008", "P002").split("/");
        JsonNode same = a.multipart("/api/param-imports", "file", "同.csv", csv("S008,P002," + String.join(",", cur) + "\n")).json();
        assertThat(same.get("status").asText()).isEqualTo("NO_CHANGE");
        assertThat(same.get("preview").isNull()).isTrue();
        assertThat(currentVersion()).isEqualTo(v);
    }

    @Test
    void versionConflictThenRePreviewWithSameFile() {
        HttpTestClient a = planner("it-ip-a", "导入预览甲");
        HttpTestClient b = planner("it-ip-b", "导入预览乙");
        JsonNode j = a.multipart("/api/param-imports", "file", "冲突.csv", csv("S008,P003,44,7,3\nS008,P004,45,7,3\n")).json();
        long id = j.get("id").asLong();
        String first = j.get("preview").get("previewId").asText();
        assertThat(saveParam(b, "S008", "P004", Map.of("safetyDays", 45, "cycleDays", 7, "moq", 3)).status()).isEqualTo(200);
        int v = currentVersion();
        HttpTestClient.Res conflict = confirm(a, first);
        assertThat(conflict.code()).isEqualTo("PARAM_VERSION_CHANGED");
        assertThat(conflict.json().get("currentVersion").asInt()).isEqualTo(v);
        assertThat(paramOf("S008", "P003")).isNotEqualTo("44/7/3");

        JsonNode again = a.post("/api/param-imports/" + id + "/impact-preview", Map.of()).json();
        assertThat(again.get("status").asText()).isEqualTo("PENDING_CONFIRM");
        assertThat(again.get("id").asLong()).isEqualTo(id);
        assertThat(again.get("preview").get("baseVersion").asInt()).isEqualTo(v);
        // S008-P004 已被乙改成同样的值：现在只有一条改动
        assertThat(again.get("preview").get("revisionCount").asInt()).isEqualTo(1);
        assertThat(again.get("preview").get("unchangedCount").asInt()).isEqualTo(1);
        assertThat(confirm(a, first).code()).isEqualTo("PREVIEW_SUPERSEDED");
        assertThat(confirm(a, again.get("preview").get("previewId").asText()).json().get("versionAfter").asInt()).isEqualTo(v + 1);
        assertThat(paramOf("S008", "P003")).isEqualTo("44/7/3");
        assertThat(recentStatus(a, id)).isEqualTo("APPLIED");
    }

    @Test
    void estimateFailureThenRetry() {
        HttpTestClient b = planner("it-ip-b", "导入预览乙");
        testSwitch("impact-estimate-failure", Map.of("loginName", "it-ip-b", "failing", true));
        JsonNode j;
        try {
            j = b.multipart("/api/param-imports", "file", "失败.csv", csv("S008,P005,46,7,3\n")).json();
            assertThat(j.get("status").asText()).isEqualTo("PENDING_CONFIRM");
            assertThat(j.get("estimateFailed").asBoolean()).isTrue();
            assertThat(j.get("preview").isNull()).isTrue();
        } finally {
            testSwitch("impact-estimate-failure", Map.of("loginName", "it-ip-b", "failing", false));
        }
        JsonNode retry = b.post("/api/param-imports/" + j.get("id").asLong() + "/impact-preview", Map.of()).json();
        assertThat(retry.get("estimateFailed").asBoolean()).isFalse();
        assertThat(retry.get("preview").get("revisionCount").asInt()).isEqualTo(1);
        b.post("/api/param-imports/" + j.get("id").asLong() + "/cancellation", Map.of());
    }

    /** 同一导入并发“确认导入”与“取消导入”：每次恰有一方成功，另一方 409，没有死锁或 500。 */
    @Test
    void concurrentConfirmAndCancel() throws Exception {
        HttpTestClient a = planner("it-ip-a", "导入预览甲");
        for (int i = 0; i < 20; i++) {
            JsonNode j = a.multipart("/api/param-imports", "file", "并发" + i + ".csv", csv(rowsFor(i * 7 + 1))).json();
            if (!"PENDING_CONFIRM".equals(j.get("status").asText())) {
                continue;
            }
            long id = j.get("id").asLong();
            String pid = j.get("preview").get("previewId").asText();
            CyclicBarrier go = new CyclicBarrier(2);
            CompletableFuture<HttpTestClient.Res> c = CompletableFuture.supplyAsync(() -> {
                await(go);
                return confirm(a, pid);
            });
            CompletableFuture<HttpTestClient.Res> x = CompletableFuture.supplyAsync(() -> {
                await(go);
                return a.post("/api/param-imports/" + id + "/cancellation", Map.of());
            });
            int cs = c.get(30, TimeUnit.SECONDS).status();
            int xs = x.get(30, TimeUnit.SECONDS).status();
            assertThat(List.of(cs, xs)).containsExactlyInAnyOrder(200, 409);
            assertThat(recentStatus(a, id)).isEqualTo(cs == 200 ? "APPLIED" : "CANCELLED");
        }
    }

    /** 估算失败后同时“重试”与“取消导入”，以及两个导入同时重试：没有死锁或 500，没有遗留待确认的预览。 */
    @Test
    void concurrentRetryAndCancel() throws Exception {
        HttpTestClient a = planner("it-ip-c", "导入预览丙");
        for (int i = 0; i < 20; i++) {
            testSwitch("impact-estimate-failure", Map.of("loginName", "it-ip-c", "failing", true));
            long id1;
            long id2;
            try {
                id1 = a.multipart("/api/param-imports", "file", "重试" + i + ".csv", csv("S009,P0" + (10 + i % 10) + ",4" + (i % 10) + ",7,3\n"))
                        .json().get("id").asLong();
                id2 = a.multipart("/api/param-imports", "file", "重试b" + i + ".csv", csv("S009,P0" + (20 + i % 10) + ",3" + (i % 10) + ",7,3\n"))
                        .json().get("id").asLong();
            } finally {
                testSwitch("impact-estimate-failure", Map.of("loginName", "it-ip-c", "failing", false));
            }
            CyclicBarrier go = new CyclicBarrier(3);
            CompletableFuture<HttpTestClient.Res> retry = CompletableFuture.supplyAsync(() -> {
                await(go);
                return a.post("/api/param-imports/" + id1 + "/impact-preview", Map.of());
            });
            CompletableFuture<HttpTestClient.Res> cancel = CompletableFuture.supplyAsync(() -> {
                await(go);
                return a.post("/api/param-imports/" + id1 + "/cancellation", Map.of());
            });
            CompletableFuture<HttpTestClient.Res> other = CompletableFuture.supplyAsync(() -> {
                await(go);
                return a.post("/api/param-imports/" + id2 + "/impact-preview", Map.of());
            });
            HttpTestClient.Res r = retry.get(30, TimeUnit.SECONDS);
            HttpTestClient.Res c = cancel.get(30, TimeUnit.SECONDS);
            HttpTestClient.Res o = other.get(30, TimeUnit.SECONDS);
            assertThat(c.status()).isEqualTo(200);
            if (r.status() != 200) {
                assertThat(r.status()).isEqualTo(409);
                assertThat(r.code()).isEqualTo("IMPORT_NOT_PENDING");
            }
            assertThat(o.status()).isEqualTo(200);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM param_preview WHERE import_id = ? AND status = 'PENDING'", Integer.class, id1))
                    .isZero();
            a.post("/api/param-imports/" + id2 + "/cancellation", Map.of());
        }
    }

    private static void await(CyclicBarrier b) {
        try {
            b.await(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void readCommittedWritesAreAllowed() {
        // 计划 H-4：读已提交级别的写事务要求 binlog_format 为 ROW（或未开二进制日志）
        List<Map<String, Object>> rows = new ArrayList<>(jdbc.queryForList("SELECT @@binlog_format AS f"));
        assertThat(String.valueOf(rows.get(0).get("f"))).isIn("ROW", "MIXED", "null");
    }
}

package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.storeplanning.invplan.batch.BatchService;
import com.storeplanning.invplan.calc.CalcHold;
import com.storeplanning.invplan.calc.CalcService;
import com.storeplanning.invplan.messaging.CalcMessages;
import com.storeplanning.invplan.messaging.CalcPublisher;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class BatchIT extends IntegrationTestBase {
    @Autowired
    CalcHold hold;
    @Autowired
    CalcService calc;
    @Autowired
    CalcPublisher publisher;
    @Autowired
    BatchService batchService;

    @BeforeEach
    void clean() throws InterruptedException {
        hold.set(false);
        BatchSupport.awaitNoActive(jdbc);
    }

    @AfterEach
    void release() {
        hold.set(false);
    }

    private long batchId(String no) {
        Long id = jdbc.queryForObject("SELECT id FROM calc_batch WHERE batch_no = ?", Long.class, no);
        return id == null ? 0 : id;
    }

    private int suggestions(String no) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM suggestion s JOIN calc_batch b ON b.id = s.batch_id WHERE b.batch_no = ?",
                Integer.class, no);
        return n == null ? 0 : n;
    }

    @Test
    void manualTriggerRunsInBackgroundAndProducesOneSuggestionPerConfiguredItem() throws Exception {
        HttpTestClient c = planner("it-batch-a", "批次计划员");
        String no = BatchSupport.trigger(c);
        BatchSupport.awaitStatus(jdbc, no, "SUCCEEDED", 30_000);
        JsonNode list = c.get("/api/batches").json();
        JsonNode b = list.get("items").get(0);
        assertThat(b.get("batchNo").asText()).isEqualTo(no);
        assertThat(b.get("triggerType").asText()).isEqualTo("MANUAL");
        assertThat(b.get("triggeredByName").asText()).isEqualTo("批次计划员");
        int missing = b.get("missingParamCount").asInt();
        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM store_product", Integer.class);
        assertThat(b.get("suggestionCount").asInt()).isEqualTo(total - missing).isEqualTo(suggestions(no));
        assertThat(b.get("completedAt").isNull()).isFalse();
        // AC9：开始、完成时间与数据库一致，缺少参数数量等于锁定时缺少参数的门店商品数
        Instant[] times = jdbc.query("SELECT started_at, completed_at FROM calc_batch WHERE batch_no = ?",
                rs -> rs.next() ? new Instant[] {rs.getTimestamp(1).toInstant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS),
                        rs.getTimestamp(2).toInstant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)} : null, no);
        Instant startedAt = java.time.OffsetDateTime.parse(b.get("startedAt").asText()).toInstant();
        assertThat(startedAt).isEqualTo(times[0]);
        assertThat(java.time.OffsetDateTime.parse(b.get("completedAt").asText()).toInstant()).isEqualTo(times[1]).isAfterOrEqualTo(startedAt);
        assertThat(b.get("paramVersionNo").asInt())
                .isEqualTo(jdbc.queryForObject("SELECT param_version_no FROM calc_batch WHERE batch_no = ?", Integer.class, no));
        assertThat(missing).isEqualTo(c.get("/api/params/summary").json().get("missingCount").asInt());

        // AC10：任取若干建议按 inputs 接口独立手算
        for (Map<String, Object> s : jdbc.queryForList("SELECT s.store_code, s.product_code, s.safety_days, s.cycle_days, s.moq,"
                + " s.suggested_stock, s.suggested_qty, s.current_stock, s.forecast_from FROM suggestion s WHERE s.batch_id = ? ORDER BY s.id LIMIT 25",
                batchId(no))) {
            int cycle = ((Number) s.get("cycle_days")).intValue();
            JsonNode in = c.get("/api/store-products/" + s.get("store_code") + "/" + s.get("product_code") + "/inputs?from="
                    + s.get("forecast_from") + "&days=" + cycle).json();
            int sum = 0;
            for (JsonNode d : in.get("forecast")) {
                sum += d.get("quantity").asInt();
            }
            int safety = ((Number) s.get("safety_days")).intValue();
            int moq = ((Number) s.get("moq")).intValue();
            int stock = in.get("currentStock").asInt();
            int suggested = (int) Math.ceil((double) sum * (safety + cycle) / cycle - 1e-9);
            int raw = suggested - stock;
            int qty = raw <= 0 ? 0 : Math.max(raw, moq);
            assertThat(((Number) s.get("suggested_stock")).intValue()).isEqualTo(suggested);
            assertThat(((Number) s.get("suggested_qty")).intValue()).isEqualTo(qty);
        }
    }

    @Test
    void onlyOneActiveBatchAtATime() throws Exception {
        HttpTestClient c = planner("it-batch-a", "批次计划员");
        hold.set(true);
        String no = BatchSupport.trigger(c);
        BatchSupport.awaitStatus(jdbc, no, "RUNNING", 15_000);
        // 遵守暂停开关的计算消费者登记正在等待的批次（端到端用例据此确认该批确实被暂停）
        long deadline = System.currentTimeMillis() + 15_000;
        while (!hold.heldBatchNos().contains(no) && System.currentTimeMillis() < deadline) {
            Thread.sleep(200);
        }
        assertThat(hold.heldBatchNos()).contains(no);
        JsonNode state = c.get("/api/test-support/calc-hold", Map.of("X-Test-Support-Token", System.getenv("AIDH_SECRET_TEST_SUPPORT_TOKEN"))).json();
        assertThat(state.get("held").asBoolean()).isTrue();
        assertThat(state.get("heldBatchNos").toString()).contains(no);
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM calc_batch", Long.class);
        HttpTestClient.Res r = c.post("/api/batches", Map.of());
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.json().get("message").asText()).isEqualTo("已有批次在计算");
        assertThat(r.json().get("activeBatchNo").asText()).isEqualTo(no);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM calc_batch", Long.class)).isEqualTo(before);
        assertThat(c.get("/api/batches").json().get("active").get("batchNo").asText()).isEqualTo(no);

        // 定时触发遇到活动批次：记“已跳过”
        BatchService.ScheduledOutcome o = batchService.triggerScheduled(990001L);
        assertThat(o.skipped()).isTrue();
        assertThat(o.batch().status()).isEqualTo("SKIPPED");
        JsonNode skipped = c.get("/api/batches").json().get("items").get(0);
        assertThat(skipped.get("triggerType").asText()).isEqualTo("SCHEDULED");
        assertThat(skipped.get("skippedNote").asText()).isEqualTo("批次 " + no + " 仍在计算，本次定时计算未执行");
        assertThat(skipped.get("paramVersionNo").isNull()).isTrue();
        // 同一 PowerJob 实例重复派发只产生一条记录
        assertThat(batchService.triggerScheduled(990001L).batch().batchNo()).isEqualTo(o.batch().batchNo());

        // 数据库唯一索引兜底
        assertThatThrownBy(() -> jdbc.update("INSERT INTO calc_batch (batch_no, trigger_type, status, started_at) VALUES ('X-1', 'MANUAL', 'QUEUED', ?)",
                Timestamp.from(Instant.now()))).isInstanceOf(DataIntegrityViolationException.class);

        hold.set(false);
        BatchSupport.awaitStatus(jdbc, no, "SUCCEEDED", 30_000);
        assertThat(hold.heldBatchNos()).doesNotContain(no);
    }

    @Test
    void batchUsesVersionLockedAtStart() throws Exception {
        HttpTestClient c = planner("it-batch-a", "批次计划员");
        saveParam(c, "S002", "P002", Map.of("safetyDays", 5, "cycleDays", 5, "moq", 5));
        hold.set(true);
        String no = BatchSupport.trigger(c);
        BatchSupport.awaitStatus(jdbc, no, "RUNNING", 15_000);
        int locked = jdbc.queryForObject("SELECT param_version_no FROM calc_batch WHERE batch_no = ?", Integer.class, no);
        assertThat(saveParam(c, "S002", "P002", Map.of("safetyDays", 40, "cycleDays", 20, "moq", 99)).status()).isEqualTo(200);
        HttpTestClient.Res imported = importAndConfirm(c, "during.csv",
                "门店编码,商品编码,安全库存天数,补货周期,最小起订量\nS002,P003,41,21,98\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(imported.status()).isEqualTo(200);
        assertThat(c.get("/api/param-imports?limit=1").json().get(0).get("status").asText()).isEqualTo("APPLIED");
        hold.set(false);
        BatchSupport.awaitStatus(jdbc, no, "SUCCEEDED", 30_000);
        Map<String, Object> s = jdbc.queryForMap("SELECT safety_days, cycle_days, moq FROM suggestion s JOIN calc_batch b ON b.id = s.batch_id"
                + " WHERE b.batch_no = ? AND s.store_code = 'S002' AND s.product_code = 'P002'", no);
        assertThat(((Number) s.get("safety_days")).intValue()).isEqualTo(5);
        assertThat(((Number) s.get("moq")).intValue()).isEqualTo(5);
        Integer newValues = jdbc.queryForObject("SELECT COUNT(*) FROM suggestion s JOIN calc_batch b ON b.id = s.batch_id"
                + " WHERE b.batch_no = ? AND (s.safety_days IN (40, 41) OR s.moq IN (98, 99))", Integer.class, no);
        assertThat(newValues).isZero();

        String next = BatchSupport.trigger(c);
        BatchSupport.awaitStatus(jdbc, next, "SUCCEEDED", 30_000);
        assertThat(jdbc.queryForObject("SELECT param_version_no FROM calc_batch WHERE batch_no = ?", Integer.class, next)).isGreaterThan(locked);
        assertThat(jdbc.queryForObject("SELECT s.safety_days FROM suggestion s JOIN calc_batch b ON b.id = s.batch_id"
                + " WHERE b.batch_no = ? AND s.store_code = 'S002' AND s.product_code = 'P002'", Integer.class, next)).isEqualTo(40);
    }

    @Test
    void duplicateResultDoesNotRewriteSuggestions() throws Exception {
        HttpTestClient c = planner("it-batch-a", "批次计划员");
        String no = BatchSupport.trigger(c);
        BatchSupport.awaitStatus(jdbc, no, "SUCCEEDED", 30_000);
        long id = batchId(no);
        int count = suggestions(no);
        jdbc.update("UPDATE suggestion SET adjusted_qty = 777, status = 'ADJUSTED' WHERE batch_id = ? ORDER BY id LIMIT 1", id);
        Map<String, Object> b = jdbc.queryForMap("SELECT param_version_no, calc_date FROM calc_batch WHERE id = ?", id);
        CalcMessages.Result again = calc.compute(id, no, ((Number) b.get("param_version_no")).intValue(),
                ((java.sql.Date) b.get("calc_date")).toLocalDate());
        publisher.sendResult(again);
        publisher.sendResult(again);
        Thread.sleep(2000);
        assertThat(suggestions(no)).isEqualTo(count);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM suggestion WHERE batch_id = ? AND adjusted_qty = 777", Integer.class, id)).isEqualTo(1);
        assertThat(BatchSupport.status(jdbc, no)).isEqualTo("SUCCEEDED");
    }

    @Test
    void timedOutBatchStaysFailedWhenLateResultArrives() throws Exception {
        HttpTestClient c = planner("it-batch-a", "批次计划员");
        hold.set(true);
        String no = BatchSupport.trigger(c);
        BatchSupport.awaitStatus(jdbc, no, "RUNNING", 15_000);
        jdbc.update("UPDATE calc_batch SET started_at = ? WHERE batch_no = ?", Timestamp.from(Instant.now().minusSeconds(31 * 60)), no);
        batchService.sweepTimeouts();
        assertThat(BatchSupport.status(jdbc, no)).isEqualTo("FAILED");
        JsonNode b = null;
        for (JsonNode x : c.get("/api/batches?size=200").json().get("items")) {
            if (x.get("batchNo").asText().equals(no)) {
                b = x;
            }
        }
        assertThat(b).isNotNull();
        assertThat(b.get("failureReason").asText()).isEqualTo("计算超时未完成，本批没有产生补货建议，请重新触发计算");
        hold.set(false);
        Thread.sleep(3000);
        assertThat(BatchSupport.status(jdbc, no)).isEqualTo("FAILED");
        assertThat(suggestions(no)).isZero();
        String next = BatchSupport.trigger(c);
        BatchSupport.awaitStatus(jdbc, next, "SUCCEEDED", 30_000);
    }

    @Test
    void missingCountFollowsStoreProductTable() throws Exception {
        HttpTestClient c = planner("it-batch-a", "批次计划员");
        int before = c.get("/api/batches/trigger-preview").json().get("missingParamCount").asInt();
        jdbc.update("INSERT INTO product (code, name) VALUES ('PX99', '临时商品')");
        jdbc.update("INSERT INTO store_product (store_code, product_code, current_stock) VALUES ('S001', 'PX99', 1)");
        try {
            assertThat(c.get("/api/batches/trigger-preview").json().get("missingParamCount").asInt()).isEqualTo(before + 1);
            assertThat(c.get("/api/params/summary").json().get("missingCount").asInt()).isEqualTo(before + 1);
        } finally {
            jdbc.update("DELETE FROM store_product WHERE product_code = 'PX99'");
            jdbc.update("DELETE FROM product WHERE code = 'PX99'");
        }
    }

    /** 评审意见：page 很大时偏移量不溢出，返回空页（计划 3.1：page 为不小于 1 的整数）。 */
    @Test
    void veryLargePageReturnsEmptyPage() throws Exception {
        HttpTestClient c = planner("it-batch-a", "批次计划员");
        for (String path : new String[] {"/api/batches", "/api/params", "/api/suggestions"}) {
            if (path.equals("/api/suggestions")) {
                String latest = jdbc.query("SELECT batch_no FROM calc_batch WHERE status = 'SUCCEEDED' ORDER BY started_at DESC LIMIT 1",
                        rs -> rs.next() ? rs.getString(1) : null);
                if (latest == null) {
                    String no = BatchSupport.trigger(c);
                    BatchSupport.awaitStatus(jdbc, no, "SUCCEEDED", 30_000);
                    latest = no;
                }
                path = path + "?batchNo=" + latest + "&";
            } else {
                path = path + "?";
            }
            HttpTestClient.Res r = c.get(path + "page=10737420&size=200");
            assertThat(r.status()).as(path).isEqualTo(200);
            assertThat(r.json().get("items").size()).as(path).isZero();
            assertThat(r.json().get("page").asInt()).as(path).isEqualTo(10737420);
        }
    }

    @Test
    void batchNumbersArePerBusinessDay() {
        assertThat(batchService.businessDate(Instant.parse("2026-12-20T16:30:00Z"))).isEqualTo(LocalDate.of(2026, 12, 21));
    }
}

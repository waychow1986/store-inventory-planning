package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 修改历史中的“首次用上的批次”（Feature 002：AC12、AC13、AC-105、AC-106；BR-6）。 */
class FirstUseIT extends IntegrationTestBase {

    private JsonNode history(HttpTestClient c, String s, String p) {
        return c.get("/api/params/" + s + "/" + p + "/history").json();
    }

    @Test
    void notYetUsedThenUsedAndSuperseded() throws Exception {
        HttpTestClient a = planner("it-fu-a", "追溯计划员");
        BatchSupport.awaitNoActive(jdbc);
        assertThat(saveParam(a, "S007", "P021", Map.of("safetyDays", 51, "cycleDays", 7, "moq", 1)).status()).isEqualTo(200);
        assertThat(saveParam(a, "S007", "P021", Map.of("safetyDays", 52, "cycleDays", 7, "moq", 1)).status()).isEqualTo(200);
        JsonNode h = history(a, "S007", "P021");
        assertThat(h.get(0).get("firstUse").get("kind").asText()).isEqualTo("NOT_YET_USED");
        assertThat(h.get(1).get("firstUse").get("kind").asText()).isEqualTo("SUPERSEDED");

        String no = BatchSupport.trigger(a);
        h = history(a, "S007", "P021");
        assertThat(h.get(0).get("firstUse").get("kind").asText()).isEqualTo("USED");
        assertThat(h.get(0).get("firstUse").get("batchNo").asText()).isEqualTo(no);
        assertThat(h.get(0).get("firstUse").get("batchStatus").asText()).isIn("QUEUED", "RUNNING", "SUCCEEDED");
        assertThat(h.get(1).get("firstUse").get("kind").asText()).isEqualTo("SUPERSEDED");
        BatchSupport.awaitStatus(jdbc, no, "SUCCEEDED", 30_000);
        assertThat(history(a, "S007", "P021").get(0).get("firstUse").get("batchStatus").asText()).isEqualTo("SUCCEEDED");

        // 失败批次同样算作用上，并显示失败状态
        assertThat(saveParam(a, "S007", "P021", Map.of("safetyDays", 53, "cycleDays", 7, "moq", 1)).status()).isEqualTo(200);
        String failed = BatchSupport.trigger(a);
        BatchSupport.awaitStatus(jdbc, failed, "SUCCEEDED", 30_000);
        jdbc.update("UPDATE calc_batch SET status = 'FAILED' WHERE batch_no = ?", failed);
        try {
            JsonNode f = history(a, "S007", "P021").get(0).get("firstUse");
            assertThat(f.get("batchNo").asText()).isEqualTo(failed);
            assertThat(f.get("batchStatus").asText()).isEqualTo("FAILED");
        } finally {
            jdbc.update("UPDATE calc_batch SET status = 'SUCCEEDED' WHERE batch_no = ?", failed);
        }
        // 历史条数、顺序、来源不变
        assertThat(history(a, "S007", "P021").size()).isEqualTo(3);
    }
}

package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;

final class BatchSupport {
    private BatchSupport() {
    }

    static String status(org.springframework.jdbc.core.JdbcTemplate jdbc, String batchNo) {
        return jdbc.queryForObject("SELECT status FROM calc_batch WHERE batch_no = ?", String.class, batchNo);
    }

    static void awaitStatus(org.springframework.jdbc.core.JdbcTemplate jdbc, String batchNo, String expected, long timeoutMs) throws InterruptedException {
        long end = System.currentTimeMillis() + timeoutMs;
        String s = null;
        while (System.currentTimeMillis() < end) {
            s = status(jdbc, batchNo);
            if (expected.equals(s)) {
                return;
            }
            Thread.sleep(200);
        }
        assertThat(s).as("批次 %s 的状态", batchNo).isEqualTo(expected);
    }

    static void awaitNoActive(org.springframework.jdbc.core.JdbcTemplate jdbc) throws InterruptedException {
        long end = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < end) {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM calc_batch WHERE status IN ('QUEUED','RUNNING')", Integer.class);
            if (n != null && n == 0) {
                return;
            }
            Thread.sleep(200);
        }
        jdbc.update("UPDATE calc_batch SET status='FAILED', failure_code='CALC_ERROR' WHERE status IN ('QUEUED','RUNNING')");
    }

    static String trigger(HttpTestClient c) {
        HttpTestClient.Res r = c.post("/api/batches", java.util.Map.of());
        assertThat(r.status()).as("触发批次").isEqualTo(201);
        JsonNode j = r.json();
        assertThat(j.get("status").asText()).isEqualTo("QUEUED");
        return j.get("batchNo").asText();
    }
}

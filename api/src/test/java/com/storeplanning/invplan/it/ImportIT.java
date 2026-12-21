package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.junit.jupiter.api.Test;

class ImportIT extends IntegrationTestBase {
    private static final String HEADER = "门店编码,商品编码,安全库存天数,补货周期,最小起订量\n";

    private int revisions() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM param_revision", Integer.class);
        return n == null ? 0 : n;
    }

    private String paramsFingerprint() {
        return String.join(";", jdbc.queryForList(
                "SELECT CONCAT(store_code, product_code, ':', safety_days, '/', cycle_days, '/', moq) FROM param_current ORDER BY 1", String.class));
    }

    @Test
    void validFileAppliesOnceWithOneVersionAndHistory() {
        HttpTestClient c = planner("it-imp-a", "导入计划员");
        jdbc.update("DELETE FROM param_current WHERE store_code='S009' AND product_code='P029'");
        int before = currentVersion();
        String body = HEADER + "S007,P001,13,7,6\nS007,P002,14,7,6\nS009,P029,3,3,0\n";
        String fp = paramsFingerprint();
        HttpTestClient.Res r = c.multipart("/api/param-imports", "file", "参数调整.csv", body.getBytes(StandardCharsets.UTF_8));
        assertThat(r.status()).isEqualTo(200);
        JsonNode j = r.json();
        // Feature 002：校验通过且有改动时先出影响预览，参数尚未生效
        assertThat(j.get("status").asText()).isEqualTo("PENDING_CONFIRM");
        assertThat(j.get("createdCount").asInt()).isEqualTo(1);
        assertThat(currentVersion()).isEqualTo(before);
        assertThat(paramsFingerprint()).isEqualTo(fp);
        HttpTestClient.Res confirmed = confirm(c, j.get("preview").get("previewId").asText());
        assertThat(confirmed.status()).isEqualTo(200);
        assertThat(confirmed.json().get("versionAfter").asInt()).isEqualTo(before + 1);
        assertThat(confirmed.json().get("importRecord").get("createdCount").asInt()).isEqualTo(1);
        assertThat(currentVersion()).isEqualTo(before + 1);
        assertThat(c.get("/api/param-imports?limit=1").json().get(0).get("status").asText()).isEqualTo("APPLIED");
        JsonNode h = c.get("/api/params/S007/P002/history").json();
        assertThat(h.get(0).get("sourceType").asText()).isEqualTo("IMPORT");
        assertThat(h.get(0).get("importFileName").asText()).isEqualTo("参数调整.csv");
        assertThat(h.get(0).get("importRowNo").asInt()).isEqualTo(3);
        assertThat(h.get(0).get("changedByName").asText()).isEqualTo("导入计划员");

        HttpTestClient.Res again = c.multipart("/api/param-imports", "file", "参数调整.csv", body.getBytes(StandardCharsets.UTF_8));
        assertThat(again.json().get("status").asText()).isEqualTo("NO_CHANGE");
        assertThat(currentVersion()).isEqualTo(before + 1);

        JsonNode recent = c.get("/api/param-imports?limit=2").json();
        assertThat(recent.get(0).get("status").asText()).isEqualTo("NO_CHANGE");
        assertThat(recent.get(1).get("versionAfter").asInt()).isEqualTo(before + 1);
    }

    @Test
    void anyRowErrorLeavesEverythingUnchanged() throws Exception {
        HttpTestClient c = planner("it-imp-a", "导入计划员");
        int before = currentVersion();
        int revs = revisions();
        String fp = paramsFingerprint();
        String body = HEADER + "S001,P001,1,1,1\nS001,P001,2,2,2\nS011,P001,1,1,1\nS002,P003,75,0,-6\n";
        HttpTestClient.Res r = c.multipart("/api/param-imports", "file", "bad.csv", body.getBytes(StandardCharsets.UTF_8));
        JsonNode j = r.json();
        assertThat(j.get("status").asText()).isEqualTo("REJECTED");
        assertThat(j.get("rejectCode").asText()).isEqualTo("ROW_ERRORS");
        assertThat(j.get("errorRowCount").asInt()).isEqualTo(4);
        assertThat(j.get("errorCount").asInt()).isEqualTo(6);
        assertThat(currentVersion()).isEqualTo(before);
        assertThat(revisions()).isEqualTo(revs);
        assertThat(paramsFingerprint()).isEqualTo(fp);

        HttpTestClient.Res x = c.get("/api/param-imports/" + j.get("id").asLong() + "/errors.xlsx");
        assertThat(x.status()).isEqualTo(200);
        try (ReadableWorkbook wb = new ReadableWorkbook(new ByteArrayInputStream(x.bytes()))) {
            long rows = wb.getFirstSheet().openStream().count();
            assertThat(rows).isEqualTo(7);
        }
    }

    @Test
    void wholeFileRejections() {
        HttpTestClient c = planner("it-imp-a", "导入计划员");
        int before = currentVersion();
        assertThat(c.multipart("/api/param-imports", "file", "a.xls", new byte[] {1}).json().get("rejectCode").asText()).isEqualTo("UNSUPPORTED_TYPE");
        assertThat(c.multipart("/api/param-imports", "file", "a.csv", new byte[0]).json().get("rejectCode").asText()).isEqualTo("EMPTY");
        assertThat(c.multipart("/api/param-imports", "file", "a.xlsx", "zip?".getBytes(StandardCharsets.UTF_8)).json().get("rejectCode").asText())
                .isEqualTo("UNREADABLE");
        JsonNode mc = c.multipart("/api/param-imports", "file", "a.csv", "门店编码,商品编码\nS001,P001\n".getBytes(StandardCharsets.UTF_8)).json();
        assertThat(mc.get("rejectCode").asText()).isEqualTo("MISSING_COLUMNS");
        assertThat(mc.get("missingColumns").size()).isEqualTo(3);
        byte[] big = new byte[10 * 1024 * 1024 + 10];
        JsonNode tl = c.multipart("/api/param-imports", "file", "big.csv", big).json();
        assertThat(tl.get("rejectCode").asText()).isEqualTo("TOO_LARGE");
        assertThat(tl.get("message").asText()).isEqualTo("文件超过上限：文件大小不能超过 10 MB");
        assertThat(currentVersion()).isEqualTo(before);
    }

    @Test
    void templatesAreDownloadableAndImportable() {
        HttpTestClient c = planner("it-imp-a", "导入计划员");
        HttpTestClient.Res csv = c.get("/api/param-imports/templates/csv");
        assertThat(csv.status()).isEqualTo(200);
        String text = new String(csv.bytes(), StandardCharsets.UTF_8);
        assertThat(text).startsWith("﻿门店编码,商品编码,安全库存天数,补货周期,最小起订量");
        assertThat(c.get("/api/param-imports/templates/xlsx").status()).isEqualTo(200);
        HttpTestClient.Res r = c.multipart("/api/param-imports", "file", "模板.csv", (text + "S010,P010,9,9,9\r\n").getBytes(StandardCharsets.UTF_8));
        assertThat(r.json().get("status").asText()).isIn("PENDING_CONFIRM", "NO_CHANGE");
    }
}

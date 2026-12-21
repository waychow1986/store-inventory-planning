package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
import org.junit.jupiter.api.Test;

class ExportIT extends IntegrationTestBase {

    @Test
    void exportMatchesPageAndExpiresAfterAnHour() throws Exception {
        BatchSupport.awaitNoActive(jdbc);
        HttpTestClient a = planner("it-exp-a", "导出计划员");
        String no = BatchSupport.trigger(a);
        BatchSupport.awaitStatus(jdbc, no, "SUCCEEDED", 30_000);
        JsonNode page = a.get("/api/suggestions?batchNo=" + no + "&storeCode=S003&size=200").json();
        long firstId = page.get("items").get(0).get("id").asLong();
        a.put("/api/suggestions/" + firstId + "/adjustment", Map.of("quantity", 0));
        page = a.get("/api/suggestions?batchNo=" + no + "&storeCode=S003&size=200").json();

        HttpTestClient.Res created = a.post("/api/exports", Map.of("batchNo", no, "storeCode", "S003"));
        assertThat(created.status()).isEqualTo(201);
        JsonNode e = created.json();
        assertThat(e.get("fileName").asText()).isEqualTo("补货建议_" + no + "_S003.xlsx");
        assertThat(e.get("rowCount").asInt()).isEqualTo(page.get("total").asInt());
        String id = e.get("exportId").asText();
        // 评审意见：有效期为生成时刻 + 1 小时（计划 3.8），生成时刻取服务端当前时间
        java.time.Instant createdAt = java.time.OffsetDateTime.parse(e.get("createdAt").asText()).toInstant();
        java.time.Instant expiresAt = java.time.OffsetDateTime.parse(e.get("expiresAt").asText()).toInstant();
        assertThat(java.time.Duration.between(createdAt, expiresAt)).isEqualTo(java.time.Duration.ofMinutes(60));
        assertThat(java.time.Duration.between(createdAt, java.time.Instant.now()).abs()).isLessThan(java.time.Duration.ofMinutes(1));
        JsonNode meta = a.get("/api/exports/" + id).json();
        assertThat(meta.get("expired").asBoolean()).isFalse();
        assertThat(java.time.OffsetDateTime.parse(meta.get("expiresAt").asText()).toInstant()).isEqualTo(expiresAt);

        HttpTestClient.Res file = a.get("/api/exports/" + id + "/file");
        assertThat(file.status()).isEqualTo(200);
        try (ReadableWorkbook wb = new ReadableWorkbook(new ByteArrayInputStream(file.bytes()))) {
            List<Row> rows = wb.getFirstSheet().read();
            assertThat(rows.get(0).getCellText(1)).isEqualTo(no);
            assertThat(rows.get(2).getCellText(1)).startsWith("门店 S003");
            assertThat(rows.get(3).getCellText(1)).isEqualTo("导出计划员");
            int h = 0;
            while (!"门店编码".equals(rows.get(h).getCellText(0))) {
                h++;
            }
            assertThat(rows.get(h).getRowNum()).isEqualTo(7);
            List<Row> data = rows.subList(h + 1, rows.size());
            assertThat(data).hasSize(page.get("total").asInt());
            for (int i = 0; i < data.size(); i++) {
                JsonNode s = page.get("items").get(i);
                Row r = data.get(i);
                assertThat(r.getCellText(2)).isEqualTo(s.get("productCode").asText());
                assertThat(r.getCellAsNumber(6).orElseThrow().intValue()).isEqualTo(s.get("suggestedQty").asInt());
                String status = r.getCellText(8);
                assertThat(status).isIn("待确认", "已调整", "已确认");
            }
            assertThat(data.get(0).getCellText(8)).isEqualTo("已调整");
            assertThat(data.get(0).getCellAsNumber(7).orElseThrow().intValue()).isZero();
            String header = rows.get(h).stream().map(c -> c == null ? "" : c.getText()).collect(Collectors.joining(","));
            assertThat(header).isEqualTo("门店编码,门店名称,商品编码,商品名称,当前库存,建议库存,建议补货量,调整后数量,状态,日均预测需求,安全库存天数,补货周期,最小起订量");
        }

        // 未登录下载不到
        assertThat(admin().get("/api/exports/" + id + "/file").status()).isEqualTo(401);
        // 1 小时后失效
        jdbc.update("UPDATE export_file SET expires_at = ? WHERE id = ?", java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(1)), id);
        assertThat(a.get("/api/exports/" + id).json().get("expired").asBoolean()).isTrue();
        HttpTestClient.Res gone = a.get("/api/exports/" + id + "/file");
        assertThat(gone.status()).isEqualTo(410);
        assertThat(gone.json().get("message").asText()).isEqualTo("下载链接已失效");

        assertThat(a.post("/api/exports", Map.of("batchNo", no, "keyword", "不存在的商品")).code()).isEqualTo("EMPTY_RESULT");
    }
}

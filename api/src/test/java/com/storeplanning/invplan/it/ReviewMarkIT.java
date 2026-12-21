package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** “参数已变，建议复核”（Feature 002：AC14、AC15、AC-103、AC-104、AC-109、AC-110；BR-7、BR-8）。 */
class ReviewMarkIT extends IntegrationTestBase {

    private Map<String, JsonNode> byProduct(HttpTestClient c, String query) {
        Map<String, JsonNode> m = new HashMap<>();
        for (JsonNode s : c.get("/api/suggestions?" + query + "&size=200").json().get("items")) {
            m.put(s.get("productCode").asText(), s);
        }
        return m;
    }

    @Test
    void markOnlyOnConfirmedChangedInLatestBatch() throws Exception {
        HttpTestClient a = planner("it-rv-a", "复核计划员");
        String older = ensureSuccessfulBatch(a);
        String no = ensureSuccessfulBatch(a);
        Map<String, JsonNode> s = byProduct(a, "batchNo=" + no + "&storeCode=S006");
        long confirmedChanged = s.get("P011").get("id").asLong();
        long confirmedSame = s.get("P012").get("id").asLong();
        int qtyBefore = s.get("P011").get("suggestedQty").asInt();
        assertThat(a.post("/api/suggestions/" + confirmedChanged + "/confirmation", Map.of()).status()).isEqualTo(200);
        assertThat(a.post("/api/suggestions/" + confirmedSame + "/confirmation", Map.of()).status()).isEqualTo(200);
        // P013 保持待确认、参数也改过；P014 先改参数后确认（AC-104）
        assertThat(saveParam(a, "S006", "P011", Map.of("safetyDays", 55, "cycleDays", 6, "moq", 1)).status()).isEqualTo(200);
        assertThat(saveParam(a, "S006", "P013", Map.of("safetyDays", 55, "cycleDays", 6, "moq", 1)).status()).isEqualTo(200);
        assertThat(saveParam(a, "S006", "P014", Map.of("safetyDays", 55, "cycleDays", 6, "moq", 1)).status()).isEqualTo(200);
        assertThat(a.post("/api/suggestions/" + s.get("P014").get("id").asLong() + "/confirmation", Map.of()).status()).isEqualTo(200);

        s = byProduct(a, "batchNo=" + no + "&storeCode=S006");
        JsonNode marked = s.get("P011");
        assertThat(marked.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(marked.get("confirmedQty").asInt()).isEqualTo(qtyBefore);
        assertThat(marked.get("review").get("latestChange").get("changedByName").asText()).isEqualTo("复核计划员");
        assertThat(marked.get("review").get("latestChange").get("sourceType").asText()).isEqualTo("SINGLE");
        assertThat(marked.get("review").get("currentSameAsBatch").asBoolean()).isFalse();
        assertThat(s.get("P012").get("review").isNull()).isTrue();
        assertThat(s.get("P013").get("review").isNull()).isTrue();
        assertThat(s.get("P014").get("review").isNull()).isFalse();

        JsonNode ov = a.get("/api/suggestions/overview").json().get("batch");
        assertThat(ov.get("reviewCount").asInt()).isGreaterThanOrEqualTo(2);
        Map<String, JsonNode> only = byProduct(a, "batchNo=" + no + "&storeCode=S006&reviewNeeded=true");
        assertThat(only.keySet()).contains("P011", "P014").doesNotContain("P012", "P013");
        assertThat(a.get("/api/suggestions?batchNo=" + no + "&reviewNeeded=true").json().get("total").asInt())
                .isEqualTo(ov.get("reviewCount").asInt());

        // 查询参数不合要求（AC-109）
        assertThat(a.get("/api/suggestions?batchNo=" + no + "&reviewNeeded=1").json().get("param").asText()).isEqualTo("reviewNeeded");
        HttpTestClient.Res olderReview = a.get("/api/suggestions?batchNo=" + older + "&reviewNeeded=true");
        assertThat(olderReview.status()).isEqualTo(400);
        assertThat(olderReview.json().get("param").asText()).isEqualTo("reviewNeeded");
        assertThat(a.get("/api/suggestions/overview?batchNo=" + older).json().get("batch").get("reviewCount").isNull()).isTrue();

        // 按复核筛选导出（AC-110）
        HttpTestClient.Res ex = a.post("/api/exports", Map.of("batchNo", no, "storeCode", "S006", "reviewNeeded", true));
        assertThat(ex.status()).isEqualTo(201);
        assertThat(ex.json().get("filtersText").asText()).endsWith("参数已变，建议复核");
        assertThat(ex.json().get("rowCount").asInt()).isEqualTo(only.size());
        assertThat(a.post("/api/exports", Map.of("batchNo", no, "reviewNeeded", "yes")).json().get("fieldErrors").get(0).get("field").asText())
                .isEqualTo("reviewNeeded");
        assertThat(a.post("/api/exports", Map.of("batchNo", older, "reviewNeeded", true)).status()).isEqualTo(400);
        HttpTestClient.Res plain = a.post("/api/exports", Map.of("batchNo", no, "storeCode", "S006"));
        assertThat(plain.json().get("filtersText").asText()).doesNotContain("复核");

        // 新批次成功后原批次不再显示（AC-103）
        String newer = ensureSuccessfulBatch(a);
        assertThat(byProduct(a, "batchNo=" + no + "&storeCode=S006").get("P011").get("review").isNull()).isTrue();
        assertThat(a.get("/api/suggestions/overview?batchNo=" + no).json().get("batch").get("reviewCount").isNull()).isTrue();
        assertThat(a.get("/api/suggestions/overview?batchNo=" + newer).json().get("batch").get("reviewCount").isNull()).isFalse();
    }
}

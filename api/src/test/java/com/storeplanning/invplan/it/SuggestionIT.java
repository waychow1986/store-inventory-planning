package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SuggestionIT extends IntegrationTestBase {

    private JsonNode firstWithMoq(HttpTestClient c, String batchNo, boolean moqPositive) {
        for (JsonNode s : c.get("/api/suggestions?batchNo=" + batchNo + "&status=PENDING&size=200").json().get("items")) {
            if ((s.get("moq").asInt() > 1) == moqPositive) {
                return s;
            }
        }
        throw new AssertionError("没有合适的建议");
    }

    @Test
    void adjustConfirmAndConflicts() throws Exception {
        BatchSupport.awaitNoActive(jdbc);
        HttpTestClient a = planner("it-sg-a", "建议计划员甲");
        HttpTestClient b = planner("it-sg-b", "建议计划员乙");
        String older = BatchSupport.trigger(a);
        BatchSupport.awaitStatus(jdbc, older, "SUCCEEDED", 30_000);
        String no = BatchSupport.trigger(a);
        BatchSupport.awaitStatus(jdbc, no, "SUCCEEDED", 30_000);

        JsonNode ov = a.get("/api/suggestions/overview").json();
        assertThat(ov.get("batch").get("batchNo").asText()).isEqualTo(no);
        assertThat(ov.get("editable").asBoolean()).isTrue();
        assertThat(a.get("/api/suggestions/overview?batchNo=20990101-01").json().get("message").asText()).isEqualTo("参数 batchNo：批次不存在");
        assertThat(a.get("/api/suggestions?batchNo=" + no + "&storeCode=S999").json().get("param").asText()).isEqualTo("storeCode");
        JsonNode filtered = a.get("/api/suggestions?batchNo=" + no + "&storeCode=S002&keyword=P01").json();
        for (JsonNode s : filtered.get("items")) {
            assertThat(s.get("storeCode").asText()).isEqualTo("S002");
            assertThat(s.get("productCode").asText()).startsWith("P01");
        }

        JsonNode s = firstWithMoq(a, no, true);
        long id = s.get("id").asLong();
        int moq = s.get("moq").asInt();
        String adj = "/api/suggestions/" + id + "/adjustment";
        assertThat(a.put(adj, Map.of("quantity", moq - 1)).json().get("fieldErrors").get(0).get("code").asText()).isEqualTo("BELOW_MOQ");
        assertThat(a.put(adj, Map.of("quantity", -1)).json().get("fieldErrors").get(0).get("code").asText()).isEqualTo("NEGATIVE");
        assertThat(a.put(adj, Map.of("quantity", 1.5)).json().get("fieldErrors").get(0).get("code").asText()).isEqualTo("NOT_INTEGER");
        assertThat(a.put(adj, "{}").json().get("fieldErrors").get(0).get("code").asText()).isEqualTo("REQUIRED");
        // 评审意见：超出 double 精度的小数不当作整数；超出 double 范围的数字是字段错误，不是 500
        assertThat(a.put(adj, "{\"quantity\": " + (moq + 5) + ".0000000000000001}").json().get("fieldErrors").get(0).get("code").asText())
                .isEqualTo("NOT_INTEGER");
        HttpTestClient.Res huge = a.put(adj, "{\"quantity\": 1e400}");
        assertThat(huge.status()).isEqualTo(400);
        assertThat(huge.json().get("fieldErrors").get(0).get("field").asText()).isEqualTo("quantity");
        JsonNode same = a.put(adj, Map.of("quantity", s.get("suggestedQty").asInt())).json();
        assertThat(same.get("changed").asBoolean()).isFalse();
        JsonNode r = a.put(adj, Map.of("quantity", moq + 5)).json();
        assertThat(r.get("changed").asBoolean()).isTrue();
        assertThat(r.get("suggestion").get("status").asText()).isEqualTo("ADJUSTED");
        assertThat(r.get("suggestion").get("suggestedQty").asInt()).isEqualTo(s.get("suggestedQty").asInt());
        assertThat(a.put(adj, Map.of("quantity", 0)).json().get("changed").asBoolean()).isTrue();
        JsonNode log = a.get("/api/suggestions/" + id + "/adjustments").json();
        assertThat(log.get("adjustments").size()).isEqualTo(2);
        assertThat(log.get("adjustments").get(0).get("afterQty").asInt()).isZero();
        assertThat(log.get("adjustments").get(0).get("adjustedByName").asText()).isEqualTo("建议计划员甲");

        // AC-108：甲先确认，乙再调整或确认不生效
        JsonNode c1 = a.post("/api/suggestions/" + id + "/confirmation", Map.of()).json();
        assertThat(c1.get("suggestion").get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(c1.get("suggestion").get("confirmedQty").asInt()).isZero();
        HttpTestClient.Res late = b.put(adj, Map.of("quantity", moq + 7));
        assertThat(late.status()).isEqualTo(409);
        assertThat(late.json().get("message").asText()).isEqualTo("这条建议已确认，不能再调整");
        assertThat(b.post("/api/suggestions/" + id + "/confirmation", Map.of()).status()).isEqualTo(409);
        JsonNode after = a.get("/api/suggestions/" + id + "/adjustments").json();
        assertThat(after.get("confirmedByName").asText()).isEqualTo("建议计划员甲");

        // AC-103：批量确认，已确认的保持原样
        List<Long> ids = new java.util.ArrayList<>();
        for (JsonNode x : a.get("/api/suggestions?batchNo=" + no + "&status=PENDING&size=3").json().get("items")) {
            ids.add(x.get("id").asLong());
        }
        ids.add(id);
        JsonNode bulk = b.post("/api/suggestions/confirmations", Map.of("ids", ids)).json();
        assertThat(bulk.get("confirmedCount").asInt()).isEqualTo(3);
        assertThat(bulk.get("alreadyConfirmedCount").asInt()).isEqualTo(1);

        // AC-104：较早批次只读
        long oldId = a.get("/api/suggestions?batchNo=" + older + "&size=1").json().get("items").get(0).get("id").asLong();
        assertThat(a.get("/api/suggestions/overview?batchNo=" + older).json().get("editable").asBoolean()).isFalse();
        HttpTestClient.Res ro = a.post("/api/suggestions/" + oldId + "/confirmation", Map.of());
        assertThat(ro.status()).isEqualTo(409);
        assertThat(ro.code()).isEqualTo("BATCH_NOT_LATEST");

        JsonNode counts = a.get("/api/suggestions/overview?batchNo=" + no).json().get("batch");
        assertThat(counts.get("confirmedCount").asInt()).isEqualTo(4);
        assertThat(a.get("/api/batches/successful").json().get(0).get("latest").asBoolean()).isTrue();
    }
}

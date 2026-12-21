package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

import com.fasterxml.jackson.databind.JsonNode;
import com.storeplanning.invplan.cache.ParamVersionCache;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** 计算出错时批次立即失败（非超时原因），随后可立即手动触发新批次（计划 D-17）。其余依赖均为真实实例。 */
class CalcErrorIT extends IntegrationTestBase {
    @MockitoSpyBean
    ParamVersionCache cache;

    @Test
    void calcErrorFailsBatchImmediately() throws Exception {
        BatchSupport.awaitNoActive(jdbc);
        HttpTestClient c = planner("it-calc-err", "出错计划员");
        doThrow(new IllegalStateException("boom")).when(cache).get(anyInt());
        String no = BatchSupport.trigger(c);
        BatchSupport.awaitStatus(jdbc, no, "FAILED", 10_000);
        JsonNode b = c.get("/api/batches").json().get("items").get(0);
        assertThat(b.get("failureReason").asText()).isEqualTo("计算未完成，本批没有产生补货建议，请重新触发计算");
        assertThat(jdbc.queryForObject("SELECT failure_code FROM calc_batch WHERE batch_no = ?", String.class, no)).isEqualTo("CALC_ERROR");
        doCallRealMethod().when(cache).get(anyInt());
        String next = BatchSupport.trigger(c);
        BatchSupport.awaitStatus(jdbc, next, "SUCCEEDED", 30_000);
    }
}

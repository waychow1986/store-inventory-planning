package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.storeplanning.invplan.schedule.PowerJobRegistrar;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tech.powerjob.common.response.JobInfoDTO;

/** 应用注册、任务创建；PowerJob 算出的下一次触发时刻等于下一个 Asia/Shanghai 02:00（计划 5.5、H-6）。派发回连只在测试环境证明（H-1）。 */
class PowerJobScheduleIT extends IntegrationTestBase {
    @Autowired
    PowerJobRegistrar registrar;

    @Test
    void jobIsRegisteredAndNextTriggerIsNextShanghaiTwoAm() throws Exception {
        long end = System.currentTimeMillis() + 90_000;
        while (!registrar.registered() && System.currentTimeMillis() < end) {
            Thread.sleep(500);
        }
        assertThat(registrar.registered()).as("PowerJob 已注册").isTrue();
        JobInfoDTO job = registrar.client().orElseThrow().fetchJob(registrar.jobId().orElseThrow()).getData();
        assertThat(job.getJobName()).isEqualTo("daily-inventory-plan");
        assertThat(job.getTimeExpression()).isEqualTo("0 0 2 * * ?");
        assertThat(job.getStatus()).isEqualTo(1);

        HttpTestClient c = planner("it-schedule", "定时计划员");
        JsonNode s = c.get("/api/schedule").json();
        assertThat(s.get("registered").asBoolean()).isTrue();
        assertThat(s.get("enabled").asBoolean()).isTrue();
        assertThat(s.get("cron").asText()).isEqualTo("0 0 2 * * ?");
        assertThat(s.get("description").asText()).isEqualTo("每天 02:00 自动计算");
        ZoneId sh = ZoneId.of("Asia/Shanghai");
        ZonedDateTime now = ZonedDateTime.now(sh);
        ZonedDateTime expected = now.toLocalDate().atTime(2, 0).atZone(sh);
        if (!expected.isAfter(now)) {
            expected = expected.plusDays(1);
        }
        OffsetDateTime next = OffsetDateTime.parse(s.get("nextTriggerAt").asText());
        assertThat(next.toInstant()).isEqualTo(expected.toInstant());
        assertThat(s.get("nextTriggerAt").asText()).endsWith("02:00:00+08:00");
    }
}

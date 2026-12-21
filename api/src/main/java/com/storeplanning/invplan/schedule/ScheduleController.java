package com.storeplanning.invplan.schedule;

import com.storeplanning.invplan.common.Times;
import com.storeplanning.invplan.config.AppProperties;
import java.time.Instant;
import java.time.ZonedDateTime;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tech.powerjob.client.PowerJobClient;
import tech.powerjob.common.response.JobInfoDTO;
import tech.powerjob.common.response.ResultDTO;

/** 定时规则：从 PowerJob 读出任务表达式与下一次触发时刻（不写死）。 */
@RestController
public class ScheduleController {
    private final PowerJobRegistrar registrar;
    private final Times times;
    private final AppProperties props;

    public ScheduleController(PowerJobRegistrar registrar, Times times, AppProperties props) {
        this.registrar = registrar;
        this.times = times;
        this.props = props;
    }

    public record ScheduleInfo(boolean registered, boolean enabled, String cron, String nextTriggerAt, String description) {
    }

    @GetMapping("/api/schedule")
    public ScheduleInfo schedule() {
        if (!registrar.registered()) {
            return new ScheduleInfo(false, false, null, null, "定时规则暂时无法读取");
        }
        try {
            PowerJobClient c = registrar.client().orElseThrow();
            ResultDTO<JobInfoDTO> r = c.fetchJob(registrar.jobId().orElseThrow());
            if (!r.isSuccess() || r.getData() == null) {
                return new ScheduleInfo(false, false, null, null, "定时规则暂时无法读取");
            }
            JobInfoDTO j = r.getData();
            Long next = j.getNextTriggerTime();
            String nextIso = next == null || next <= 0 ? null : times.iso(Instant.ofEpochMilli(next));
            String desc = "定时规则暂时无法读取";
            if (next != null && next > 0) {
                ZonedDateTime z = Instant.ofEpochMilli(next).atZone(props.zone());
                desc = String.format("每天 %02d:%02d 自动计算", z.getHour(), z.getMinute());
            }
            return new ScheduleInfo(true, Integer.valueOf(1).equals(j.getStatus()), j.getTimeExpression(), nextIso, desc);
        } catch (RuntimeException e) {
            return new ScheduleInfo(false, false, null, null, "定时规则暂时无法读取");
        }
    }
}

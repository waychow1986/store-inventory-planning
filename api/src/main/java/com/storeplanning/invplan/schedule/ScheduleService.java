package com.storeplanning.invplan.schedule;

import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.common.PlannerTestSwitch;
import com.storeplanning.invplan.common.Times;
import com.storeplanning.invplan.config.AppProperties;
import java.time.Instant;
import java.time.ZonedDateTime;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tech.powerjob.client.PowerJobClient;
import tech.powerjob.common.response.JobInfoDTO;
import tech.powerjob.common.response.ResultDTO;

/**
 * 定时规则：从 PowerJob 读出任务表达式与下一次触发时刻（不写死）。计算批次页（/api/schedule）与“与计算的先后”共用，
 * 保证两处显示一致。会经网络访问 PowerJob，调用方不得在数据库事务或锁内调用（计划 5.7）。
 */
@Service
public class ScheduleService {
    public static final String UNAVAILABLE = "定时规则暂时无法读取";
    private final PowerJobRegistrar registrar;
    private final Times times;
    private final AppProperties props;
    private final PlannerTestSwitch unavailableSwitch;

    public ScheduleService(PowerJobRegistrar registrar, Times times, AppProperties props, StringRedisTemplate redis) {
        this.registrar = registrar;
        this.times = times;
        this.props = props;
        this.unavailableSwitch = new PlannerTestSwitch(redis, props, "invplan:test:schedule-unavailable");
    }

    public record ScheduleInfo(boolean registered, boolean enabled, String cron, String nextTriggerAt, String description) {
        /** 下一次定时计算可用：已注册、已启用且有下一次触发时间（A-11）。 */
        public boolean available() {
            return registered && enabled && nextTriggerAt != null;
        }
    }

    public PlannerTestSwitch unavailableSwitch() {
        return unavailableSwitch;
    }

    private static ScheduleInfo unreadable() {
        return new ScheduleInfo(false, false, null, null, UNAVAILABLE);
    }

    public ScheduleInfo read(CurrentPlanner planner) {
        if (planner != null && unavailableSwitch.on(planner.loginName())) {
            return unreadable();
        }
        if (!registrar.registered()) {
            return unreadable();
        }
        try {
            PowerJobClient c = registrar.client().orElseThrow();
            ResultDTO<JobInfoDTO> r = c.fetchJob(registrar.jobId().orElseThrow());
            if (!r.isSuccess() || r.getData() == null) {
                return unreadable();
            }
            JobInfoDTO j = r.getData();
            Long next = j.getNextTriggerTime();
            String nextIso = next == null || next <= 0 ? null : times.iso(Instant.ofEpochMilli(next));
            String desc = UNAVAILABLE;
            if (next != null && next > 0) {
                ZonedDateTime z = Instant.ofEpochMilli(next).atZone(props.zone());
                desc = String.format("每天 %02d:%02d 自动计算", z.getHour(), z.getMinute());
            }
            return new ScheduleInfo(true, Integer.valueOf(1).equals(j.getStatus()), j.getTimeExpression(), nextIso, desc);
        } catch (RuntimeException e) {
            return unreadable();
        }
    }
}

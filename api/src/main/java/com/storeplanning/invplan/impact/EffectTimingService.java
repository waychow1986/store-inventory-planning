package com.storeplanning.invplan.impact;

import com.storeplanning.invplan.batch.BatchRepository;
import com.storeplanning.invplan.schedule.ScheduleService;
import org.springframework.stereotype.Component;

/**
 * 组装“与计算的先后”（计划 5.7）：活动批次在调用方事务内读取（同库单行查询）；定时规则由调用方在开启事务前读好传入，
 * 本类不访问 PowerJob。
 */
@Component
public class EffectTimingService {
    private final BatchRepository batches;

    public EffectTimingService(BatchRepository batches) {
        this.batches = batches;
    }

    public EffectTiming build(int currentVersion, Integer nextVersion, ScheduleService.ScheduleInfo schedule) {
        EffectTiming.ActiveBatch active = batches.active()
                .map(b -> new EffectTiming.ActiveBatch(b.batchNo(), b.status(), b.paramVersionNo())).orElse(null);
        return new EffectTiming(currentVersion, nextVersion, active, schedule(schedule));
    }

    static EffectTiming.Schedule schedule(ScheduleService.ScheduleInfo s) {
        if (s == null || !s.available()) {
            return new EffectTiming.Schedule(false, null, ScheduleService.UNAVAILABLE);
        }
        return new EffectTiming.Schedule(true, s.nextTriggerAt(), s.description());
    }
}

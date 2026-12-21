package com.storeplanning.invplan.schedule;

import com.storeplanning.invplan.auth.CurrentPlanner;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 定时规则：从 PowerJob 读出任务表达式与下一次触发时刻（读取逻辑在 {@link ScheduleService}）。 */
@RestController
public class ScheduleController {
    private final ScheduleService service;

    public ScheduleController(ScheduleService service) {
        this.service = service;
    }

    @GetMapping("/api/schedule")
    public ScheduleService.ScheduleInfo schedule(CurrentPlanner planner) {
        return service.read(planner);
    }
}

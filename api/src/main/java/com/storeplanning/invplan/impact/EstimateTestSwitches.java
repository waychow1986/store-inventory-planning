package com.storeplanning.invplan.impact;

import com.storeplanning.invplan.common.PlannerTestSwitch;
import com.storeplanning.invplan.config.AppProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** 影响估算的两个测试开关（只在测试造数入口开放时生效，按计划员登录名，计划 3.9）。 */
@Component
public class EstimateTestSwitches {
    private final PlannerTestSwitch failure;
    private final PlannerTestSwitch noSuccessfulBatch;

    public EstimateTestSwitches(StringRedisTemplate redis, AppProperties props) {
        this.failure = new PlannerTestSwitch(redis, props, "invplan:test:impact-estimate-failure");
        this.noSuccessfulBatch = new PlannerTestSwitch(redis, props, "invplan:test:no-successful-batch");
    }

    public PlannerTestSwitch failure() {
        return failure;
    }

    public PlannerTestSwitch noSuccessfulBatch() {
        return noSuccessfulBatch;
    }
}

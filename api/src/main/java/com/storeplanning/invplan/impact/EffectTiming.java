package com.storeplanning.invplan.impact;

/** 与计算的先后（计划 3.1 EffectTiming；FR-018）。页面按这些字段写出文字。 */
public record EffectTiming(int currentVersion, Integer nextVersion, ActiveBatch activeBatch, Schedule schedule) {

    public record ActiveBatch(String batchNo, String status, Integer paramVersionNo) {
    }

    public record Schedule(boolean available, String nextTriggerAt, String description) {
    }
}

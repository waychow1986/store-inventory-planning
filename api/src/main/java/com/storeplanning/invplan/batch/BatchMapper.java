package com.storeplanning.invplan.batch;

import com.storeplanning.invplan.common.Times;
import org.springframework.stereotype.Component;

@Component
public class BatchMapper {
    public static final String TIMEOUT_REASON = "计算超时未完成，本批没有产生补货建议，请重新触发计算";
    public static final String ERROR_REASON = "计算未完成，本批没有产生补货建议，请重新触发计算";
    private final Times times;

    public BatchMapper(Times times) {
        this.times = times;
    }

    public BatchDto toDto(BatchRow b) {
        String reason = null;
        if ("FAILED".equals(b.status())) {
            reason = "TIMEOUT".equals(b.failureCode()) ? TIMEOUT_REASON : ERROR_REASON;
        }
        String skipped = "SKIPPED".equals(b.status()) ? "批次 " + b.skippedBecauseBatchNo() + " 仍在计算，本次定时计算未执行" : null;
        return new BatchDto(b.batchNo(), b.triggerType(), b.triggeredByName(), b.status(), times.iso(b.startedAt()),
                times.iso(b.completedAt()), b.paramVersionNo(), b.missingParamCount(),
                "SUCCEEDED".equals(b.status()) ? b.suggestionCount() : null, reason, skipped);
    }
}

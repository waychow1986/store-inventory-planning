package com.storeplanning.invplan.schedule;

import com.storeplanning.invplan.batch.BatchService;
import org.springframework.stereotype.Component;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;
import tech.powerjob.worker.core.processor.sdk.BasicProcessor;

/** PowerJob 定时任务处理器：只调用触发服务，与 02:00 定时计算走同一条路径。 */
@Component
public class ScheduledCalcProcessor implements BasicProcessor {
    private final BatchService batches;

    public ScheduledCalcProcessor(BatchService batches) {
        this.batches = batches;
    }

    @Override
    public ProcessResult process(TaskContext context) {
        BatchService.ScheduledOutcome o = batches.triggerScheduled(context.getInstanceId());
        return new ProcessResult(true, o.skipped() ? "skipped, active " + o.activeBatchNo() : "created " + o.batch().batchNo());
    }
}

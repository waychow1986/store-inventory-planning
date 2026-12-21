package com.storeplanning.invplan.batch;

import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.DependencyUnavailableException;
import com.storeplanning.invplan.config.AppProperties;
import com.storeplanning.invplan.messaging.CalcMessages;
import com.storeplanning.invplan.messaging.CalcPublisher;
import com.storeplanning.invplan.param.ParamVersionService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 触发与单批互斥（计划 5.2）、30 分钟超时（5.4）。 */
@Service
public class BatchService {
    private static final Logger log = LoggerFactory.getLogger(BatchService.class);
    private final BatchRepository repo;
    private final ParamVersionService versions;
    private final CalcPublisher publisher;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final AppProperties props;
    private final Duration timeout;

    public BatchService(BatchRepository repo, ParamVersionService versions, CalcPublisher publisher, TransactionTemplate tx,
                        Clock clock, AppProperties props) {
        this.repo = repo;
        this.versions = versions;
        this.publisher = publisher;
        this.tx = tx;
        this.clock = clock;
        this.props = props;
        this.timeout = Duration.ofMinutes(props.calcTimeoutMinutes());
    }

    public Duration timeout() {
        return timeout;
    }

    /** 每 30 秒一次的超时判定。 */
    @Scheduled(fixedDelay = 30_000, initialDelay = 10_000)
    public void sweepTimeouts() {
        try {
            int n = repo.failTimedOut(clock.instant(), timeout);
            if (n > 0) {
                log.info("{} 个批次超过 {} 分钟未完成，已判为失败", n, timeout.toMinutes());
            }
        } catch (RuntimeException e) {
            log.warn("超时判定未能执行（{}）", e.getClass().getSimpleName());
        }
    }

    public LocalDate businessDate(Instant at) {
        return LocalDate.ofInstant(at, props.zone());
    }

    private BatchRow create(String triggerType, CurrentPlanner planner, Long powerJobInstanceId, Instant now) {
        int version = versions.lockShared();
        ParamVersionService.Stats st = versions.countFor(version);
        LocalDate day = businessDate(now);
        String no = repo.nextBatchNo(day);
        long id = repo.insert(new BatchRepository.NewBatch(no, triggerType, planner == null ? null : planner.id(),
                planner == null ? null : planner.displayName(), powerJobInstanceId, "QUEUED", now, day, version,
                st.missingCount(), st.configuredCount(), null));
        return repo.findById(id).orElseThrow();
    }

    /** 手动触发：已有排队或计算中的批次时 409，不新建批次。 */
    public BatchRow triggerManual(CurrentPlanner planner) {
        BatchRow created;
        try {
            created = tx.execute(s -> {
                repo.lockTrigger();
                Instant now = clock.instant();
                repo.failTimedOut(now, timeout);
                Optional<BatchRow> active = repo.active();
                if (active.isPresent()) {
                    throw ApiException.conflict("BATCH_IN_PROGRESS", "已有批次在计算").with("activeBatchNo", active.get().batchNo());
                }
                return create("MANUAL", planner, null, now);
            });
        } catch (DataIntegrityViolationException e) {
            Optional<BatchRow> active = repo.active();
            throw ApiException.conflict("BATCH_IN_PROGRESS", "已有批次在计算").with("activeBatchNo", active.map(BatchRow::batchNo).orElse(null));
        }
        dispatch(created);
        log.info("手动触发批次 {}，参数版本 v{}", created.batchNo(), created.paramVersionNo());
        return repo.findById(created.id()).orElseThrow();
    }

    public record ScheduledOutcome(BatchRow batch, boolean skipped, String activeBatchNo) {
    }

    /** 定时触发（PowerJob 处理器）：有活动批次时记一条“已跳过”；同一 PowerJob 实例重复派发只产生一条记录。 */
    public ScheduledOutcome triggerScheduled(long powerJobInstanceId) {
        Optional<BatchRow> existing = repo.findByPowerJobInstance(powerJobInstanceId);
        if (existing.isPresent()) {
            BatchRow b = existing.get();
            return new ScheduledOutcome(b, "SKIPPED".equals(b.status()), b.skippedBecauseBatchNo());
        }
        ScheduledOutcome outcome;
        try {
            outcome = tx.execute(s -> {
                repo.lockTrigger();
                Optional<BatchRow> again = repo.findByPowerJobInstance(powerJobInstanceId);
                if (again.isPresent()) {
                    return new ScheduledOutcome(again.get(), "SKIPPED".equals(again.get().status()), again.get().skippedBecauseBatchNo());
                }
                Instant now = clock.instant();
                repo.failTimedOut(now, timeout);
                Optional<BatchRow> active = repo.active();
                if (active.isPresent()) {
                    LocalDate day = businessDate(now);
                    long id = repo.insert(new BatchRepository.NewBatch(repo.nextBatchNo(day), "SCHEDULED", null, null, powerJobInstanceId,
                            "SKIPPED", now, null, null, null, null, active.get().batchNo()));
                    return new ScheduledOutcome(repo.findById(id).orElseThrow(), true, active.get().batchNo());
                }
                return new ScheduledOutcome(create("SCHEDULED", null, powerJobInstanceId, now), false, null);
            });
        } catch (DataIntegrityViolationException e) {
            Optional<BatchRow> b = repo.findByPowerJobInstance(powerJobInstanceId);
            if (b.isPresent()) {
                return new ScheduledOutcome(b.get(), "SKIPPED".equals(b.get().status()), b.get().skippedBecauseBatchNo());
            }
            throw e;
        }
        if (!outcome.skipped()) {
            dispatch(outcome.batch());
            log.info("定时触发批次 {}，参数版本 v{}", outcome.batch().batchNo(), outcome.batch().paramVersionNo());
        } else {
            log.info("定时触发已跳过：批次 {} 仍在计算", outcome.activeBatchNo());
        }
        return outcome;
    }

    private void dispatch(BatchRow b) {
        try {
            publisher.sendRequest(new CalcMessages.Request(b.id(), b.batchNo(), b.paramVersionNo(), b.calcDate().toString()));
        } catch (RuntimeException e) {
            repo.markFailed(b.id(), "CALC_ERROR", clock.instant());
            throw new DependencyUnavailableException("计算请求发送失败", e);
        }
    }
}

package com.storeplanning.invplan.impact;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.batch.BatchRow;
import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.PageResult;
import com.storeplanning.invplan.common.QueryParams;
import com.storeplanning.invplan.common.Times;
import com.storeplanning.invplan.param.ParamItem;
import com.storeplanning.invplan.param.ParamRepository;
import com.storeplanning.invplan.param.ParamService;
import com.storeplanning.invplan.param.ParamValues;
import com.storeplanning.invplan.param.ParamVersionService;
import com.storeplanning.invplan.paramimport.ImportRepository;
import com.storeplanning.invplan.schedule.ScheduleService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 影响预览：生成（单条、导入）、确认、取消与明细（计划 5.1～5.3）。
 * 预览只写 param_preview / param_preview_item；确认只按预览编号进行，在版本头写锁下比较打开预览时的版本，相同才把预览中保存的改动写入。
 * 定时规则（经网络读 PowerJob）一律在开启事务之前读好。
 */
@Service
public class PreviewService {
    private static final Logger log = LoggerFactory.getLogger(PreviewService.class);
    private static final Pattern UUID_PATTERN = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    public static final String VERSION_CHANGED_MESSAGE = "参数已被他人修改，请重新查看影响后再保存";
    private final ParamRepository params;
    private final ParamService paramService;
    private final ParamVersionService versions;
    private final ImpactEstimator estimator;
    private final EffectTimingService timing;
    private final ScheduleService schedule;
    private final PreviewRepository previews;
    private final ImportRepository imports;
    private final TransactionTemplate tx;
    private final TransactionTemplate rc;
    private final Clock clock;
    private final Times times;
    private final ObjectMapper mapper;

    public PreviewService(ParamRepository params, ParamService paramService, ParamVersionService versions, ImpactEstimator estimator,
                          EffectTimingService timing, ScheduleService schedule, PreviewRepository previews, ImportRepository imports,
                          TransactionTemplate tx, PlatformTransactionManager txManager, Clock clock, Times times, ObjectMapper mapper) {
        this.params = params;
        this.paramService = paramService;
        this.versions = versions;
        this.estimator = estimator;
        this.timing = timing;
        this.schedule = schedule;
        this.previews = previews;
        this.imports = imports;
        this.tx = tx;
        this.rc = readCommitted(txManager);
        this.clock = clock;
        this.times = times;
        this.mapper = mapper;
    }

    /** 会加锁或写预览行的事务用读已提交（计划 5.3、D-14）：加锁查询只锁命中的行，不锁空隙。 */
    public static TransactionTemplate readCommitted(PlatformTransactionManager txManager) {
        TransactionTemplate t = new TransactionTemplate(txManager);
        t.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return t;
    }

    public record CompareBatch(String batchNo, Integer paramVersionNo, String calcDate) {
        static CompareBatch of(BatchRow b) {
            return b == null ? null : new CompareBatch(b.batchNo(), b.paramVersionNo(), b.calcDate() == null ? null : b.calcDate().toString());
        }
    }

    public record SingleImpact(int changedCount, int newlyIncludedCount) {
    }

    public record SinglePreview(String previewId, String kind, int baseVersion, String createdAt, ImpactItem item,
                                CompareBatch compareBatch, SingleImpact impact, EffectTiming timing) {
    }

    public record SingleResult(boolean changed, int currentVersion, ParamItem item, SinglePreview preview) {
    }

    public record ImportImpact(int changedCount, int newlyIncludedCount, int unchangedQtyCount, int qtyBeforeTotal, int qtyAfterTotal,
                               int qtyDiffTotal, int confirmedCount) {
    }

    public record CodeCount(String code, String name, int count) {
    }

    public record ImportPreview(String previewId, String kind, int baseVersion, String createdAt, long importId, String fileName,
                                Integer dataRowCount, int updatedCount, int createdCount, int unchangedCount, int revisionCount,
                                CompareBatch compareBatch, ImportImpact impact, List<CodeCount> stores, List<CodeCount> products,
                                EffectTiming timing) {
    }

    public record ImportRecordSummary(long id, String fileName, Integer dataRowCount, Integer createdCount, Integer updatedCount,
                                      Integer unchangedCount) {
    }

    public record ConfirmResult(String previewId, String kind, int versionBefore, int versionAfter, int revisionCount, ParamItem item,
                                ImportRecordSummary importRecord, EffectTiming timing, boolean duplicate) {
    }

    public record CancelResult(String previewId, String status, int currentVersion) {
    }

    private static ApiException notFound() {
        return ApiException.notFound("PREVIEW_NOT_FOUND", "影响预览不存在或已失效");
    }

    private static ApiException estimateFailed() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "IMPACT_ESTIMATE_FAILED", "暂时无法估算这次修改的影响，参数没有保存");
    }

    /** 估算；任何失败都按“估算失败”处理，日志只记异常类名（SEC-3）。 */
    private Optional<ImpactEstimator.Estimate> tryEstimate(List<ImpactEstimator.Change> changes, CurrentPlanner planner) {
        try {
            return Optional.of(estimator.estimate(changes, planner));
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("影响估算失败（{}）", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    // ---------- 单条 ----------

    public SingleResult previewSingle(String storeCode, String productCode, JsonNode body, CurrentPlanner planner, String sessionKey) {
        params.find(storeCode, productCode).orElseThrow(() -> ApiException.notFound("STORE_PRODUCT_NOT_FOUND", "门店商品不存在"));
        ParamValues v = ParamService.validate(body);
        ScheduleService.ScheduleInfo sch = schedule.read(planner);
        return tx.execute(s -> {
            int base = versions.currentVersion();
            Optional<ParamValues> cur = params.current(storeCode, productCode);
            ParamItem item = params.find(storeCode, productCode).orElseThrow();
            if (cur.isPresent() && cur.get().equals(v)) {
                return new SingleResult(false, base, item, null);
            }
            ImpactEstimator.Estimate e = tryEstimate(List.of(new ImpactEstimator.Change(storeCode, productCode, null, cur.orElse(null), v)),
                    planner).orElseThrow(PreviewService::estimateFailed);
            ImpactItem ii = e.items().get(0);
            String id = UUID.randomUUID().toString();
            Instant now = clock.instant();
            previews.insert(id, "SINGLE", planner, sessionKey, base, null, storeCode, productCode,
                    e.compareBatch() == null ? null : e.compareBatch().id(), now);
            previews.insertItems(id, List.of(ii));
            SingleImpact impact = e.compareBatch() == null ? null : new SingleImpact(ii.qtyChanged() ? 1 : 0, ii.inBatch() ? 0 : 1);
            log.info("已生成单条影响预览");
            return new SingleResult(true, base, item, new SinglePreview(id, "SINGLE", base, times.iso(now), ii,
                    CompareBatch.of(e.compareBatch()), impact, timing.build(base, base + 1, sch)));
        });
    }

    // ---------- 导入 ----------

    /**
     * 在持有导入记录锁的读已提交事务内估算并插入导入预览（上传的事务 B、重新查看影响共用，计划 5.6）。
     * 估算失败时返回空（导入记录保持“未确认，未生效”）。
     */
    public Optional<ImportPreview> createImportPreview(ImportRepository.Row rec, int base, List<ImpactEstimator.Change> changes,
                                                       int created, int updated, int unchanged, CurrentPlanner planner,
                                                       String sessionKey, ScheduleService.ScheduleInfo sch) {
        Optional<ImpactEstimator.Estimate> est = tryEstimate(changes, planner);
        if (est.isEmpty()) {
            return Optional.empty();
        }
        ImpactEstimator.Estimate e = est.get();
        String id = UUID.randomUUID().toString();
        Instant now = clock.instant();
        previews.insert(id, "IMPORT", planner, sessionKey, base, rec.id(), null, null,
                e.compareBatch() == null ? null : e.compareBatch().id(), now);
        previews.insertItems(id, e.items());
        log.info("已生成导入影响预览，{} 条", e.items().size());
        return Optional.of(new ImportPreview(id, "IMPORT", base, times.iso(now), rec.id(), rec.fileName(), rec.dataRowCount(), updated,
                created, unchanged, updated + created, CompareBatch.of(e.compareBatch()),
                e.compareBatch() == null ? null : importImpact(e.items()), codeCounts(e.items(), true), codeCounts(e.items(), false),
                timing.build(base, base + 1, sch)));
    }

    static ImportImpact importImpact(List<ImpactItem> items) {
        int changed = 0;
        int newly = 0;
        int same = 0;
        int before = 0;
        int after = 0;
        int confirmed = 0;
        for (ImpactItem i : items) {
            if (i.qtyChanged()) {
                changed++;
            } else {
                same++;
            }
            if (!i.inBatch()) {
                newly++;
            }
            before += i.qtyBefore() == null ? 0 : i.qtyBefore();
            after += i.qtyAfter() == null ? 0 : i.qtyAfter();
            if ("CONFIRMED".equals(i.suggestionStatus())) {
                confirmed++;
            }
        }
        return new ImportImpact(changed, newly, same, before, after, after - before, confirmed);
    }

    static List<CodeCount> codeCounts(List<ImpactItem> items, boolean stores) {
        Map<String, String> names = new TreeMap<>();
        Map<String, Integer> counts = new TreeMap<>();
        for (ImpactItem i : items) {
            String code = stores ? i.storeCode() : i.productCode();
            names.put(code, stores ? i.storeName() : i.productName());
            counts.merge(code, 1, Integer::sum);
        }
        return counts.entrySet().stream().map(en -> new CodeCount(en.getKey(), names.get(en.getKey()), en.getValue())).toList();
    }

    // ---------- 确认与取消 ----------

    private PreviewRepository.PreviewRow owned(Optional<PreviewRepository.PreviewRow> row, CurrentPlanner planner, String sessionKey) {
        PreviewRepository.PreviewRow p = row.orElseThrow(PreviewService::notFound);
        if (p.plannerId() != planner.id() || !p.sessionKey().equals(sessionKey)) {
            throw notFound();
        }
        return p;
    }

    private static void checkId(String previewId) {
        if (previewId == null || !UUID_PATTERN.matcher(previewId).matches()) {
            throw notFound();
        }
    }

    public ConfirmResult confirm(String previewId, CurrentPlanner planner, String sessionKey) {
        checkId(previewId);
        ScheduleService.ScheduleInfo sch = schedule.read(planner);
        return rc.execute(s -> {
            int current = versions.lockForWrite();
            PreviewRepository.PreviewRow head = previews.find(previewId).orElseThrow(PreviewService::notFound);
            ImportRepository.Row rec = null;
            if ("IMPORT".equals(head.kind())) {
                rec = imports.lock(head.importId()).orElseThrow(PreviewService::notFound);
            }
            PreviewRepository.PreviewRow p = owned(previews.lock(previewId), planner, sessionKey);
            switch (p.status()) {
                case "CONFIRMED" -> {
                    return duplicate(p);
                }
                case "CANCELLED" -> throw ApiException.conflict("PREVIEW_CANCELLED", "这份影响预览已取消，参数没有保存");
                case "SUPERSEDED" -> throw ApiException.conflict("PREVIEW_SUPERSEDED", "这份影响预览已失效，请重新查看影响后再保存");
                default -> {
                }
            }
            if (rec != null && !"PENDING_CONFIRM".equals(rec.status())) {
                throw ApiException.conflict("PREVIEW_CANCELLED", "这份影响预览已取消，参数没有保存");
            }
            if (current != p.baseVersion()) {
                log.info("确认未保存：参数版本已变化");
                throw ApiException.conflict("PARAM_VERSION_CHANGED", VERSION_CHANGED_MESSAGE)
                        .with("previewVersion", p.baseVersion()).with("currentVersion", current);
            }
            List<ImpactItem> items = previews.items(previewId);
            List<ParamService.Change> changes = items.stream()
                    .map(i -> new ParamService.Change(i.storeCode(), i.productCode(), i.rowNo(), i.before(), i.after())).toList();
            Instant now = clock.instant();
            int after;
            ParamItem item = null;
            ImportRecordSummary summary = null;
            if (rec == null) {
                ImpactItem i = items.get(0);
                after = paramService.applyChanges(current, changes, planner, "SINGLE", null, null,
                        ParamService.singleSummary(i.storeCode(), i.storeName(), i.productCode(), i.productName()), now);
                item = params.find(i.storeCode(), i.productCode()).orElseThrow();
            } else {
                after = paramService.applyChanges(current, changes, planner, "IMPORT", rec.id(), rec.fileName(),
                        rec.fileName() + "，" + rec.dataRowCount() + " 行", now);
                imports.finish(rec.id(), "APPLIED", nz(rec.createdCount()), nz(rec.updatedCount()), nz(rec.unchangedCount()), after);
                summary = new ImportRecordSummary(rec.id(), rec.fileName(), rec.dataRowCount(), rec.createdCount(), rec.updatedCount(),
                        rec.unchangedCount());
            }
            ConfirmResult result = new ConfirmResult(previewId, p.kind(), current, after, changes.size(), item, summary,
                    timing.build(after, null, sch), false);
            previews.confirm(previewId, now, after, json(result));
            log.info("影响预览已确认：版本 {} → {}，{} 条", current, after, changes.size());
            return result;
        });
    }

    private static int nz(Integer n) {
        return n == null ? 0 : n;
    }

    private String json(ConfirmResult r) {
        try {
            return mapper.writeValueAsString(r);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private ConfirmResult duplicate(PreviewRepository.PreviewRow p) {
        try {
            ConfirmResult r = mapper.readValue(p.resultJson(), ConfirmResult.class);
            return new ConfirmResult(r.previewId(), r.kind(), r.versionBefore(), r.versionAfter(), r.revisionCount(), r.item(),
                    r.importRecord(), r.timing(), true);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public CancelResult cancel(String previewId, CurrentPlanner planner, String sessionKey) {
        checkId(previewId);
        return rc.execute(s -> {
            PreviewRepository.PreviewRow head = previews.find(previewId).orElseThrow(PreviewService::notFound);
            ImportRepository.Row rec = null;
            if ("IMPORT".equals(head.kind())) {
                rec = imports.lock(head.importId()).orElseThrow(PreviewService::notFound);
            }
            PreviewRepository.PreviewRow p = owned(previews.lock(previewId), planner, sessionKey);
            String status = p.status();
            if ("CONFIRMED".equals(status)) {
                throw ApiException.conflict("PREVIEW_CONFIRMED", "这份影响预览已确认保存，不能取消");
            }
            if ("PENDING".equals(status)) {
                Instant now = clock.instant();
                previews.decide(previewId, "CANCELLED", now);
                status = "CANCELLED";
                if (rec != null && "PENDING_CONFIRM".equals(rec.status())) {
                    imports.setStatus(rec.id(), "CANCELLED");
                }
                log.info("影响预览已取消");
            }
            return new CancelResult(previewId, status, versions.currentVersion());
        });
    }

    /** 导入的待确认预览全部置为指定状态（须在持有导入记录锁的读已提交事务内调用）。 */
    public void closePendingOfImport(long importId, String status) {
        Instant now = clock.instant();
        for (PreviewRepository.PreviewRow p : previews.lockByImport(importId)) {
            if ("PENDING".equals(p.status())) {
                previews.decide(p.id(), status, now);
            }
        }
    }

    private static final Set<String> BOOLEAN = Set.of("true", "false");

    public PageResult<ImpactItem> items(String previewId, QueryParams q, CurrentPlanner planner, String sessionKey) {
        String store = q.optString("storeCode", 16);
        if (store != null && !params.storeExists(store)) {
            throw ApiException.badQuery("storeCode", "门店不存在");
        }
        boolean changedOnly = "true".equals(q.optEnum("changedOnly", BOOLEAN));
        QueryParams.Paging paging = q.paging();
        checkId(previewId);
        owned(previews.find(previewId), planner, sessionKey);
        return previews.page(previewId, store, changedOnly, paging);
    }
}

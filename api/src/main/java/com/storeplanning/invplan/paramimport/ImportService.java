package com.storeplanning.invplan.paramimport;

import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.Times;
import com.storeplanning.invplan.impact.ImpactEstimator;
import com.storeplanning.invplan.impact.PreviewService;
import com.storeplanning.invplan.schedule.ScheduleService;
import com.storeplanning.invplan.param.ParamRepository;
import com.storeplanning.invplan.param.ParamValues;
import com.storeplanning.invplan.param.ParamVersionService;
import com.storeplanning.invplan.storage.ObjectStorage;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 参数导入：先整体校验；全部通过且有改动时先出影响预览，确认后才一次生效（Feature 002 计划 5.6）。 */
@Service
public class ImportService {
    private static final Logger log = LoggerFactory.getLogger(ImportService.class);
    private final ImportRepository repo;
    private final ParamRepository params;
    private final ParamVersionService versions;
    private final ObjectStorage storage;
    private final TransactionTemplate tx;
    private final TransactionTemplate rc;
    private final Clock clock;
    private final Times times;
    private final PreviewService previews;
    private final ScheduleService schedule;

    public ImportService(ImportRepository repo, ParamRepository params, ParamVersionService versions, ObjectStorage storage,
                         TransactionTemplate tx, PlatformTransactionManager txManager, Clock clock, Times times,
                         PreviewService previews, ScheduleService schedule) {
        this.rc = PreviewService.readCommitted(txManager);
        this.previews = previews;
        this.schedule = schedule;
        this.repo = repo;
        this.params = params;
        this.versions = versions;
        this.storage = storage;
        this.tx = tx;
        this.clock = clock;
        this.times = times;
    }

    static String safeFileName(String original) {
        String n = original == null ? "" : original;
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        n = n.substring(slash + 1).strip();
        if (n.isEmpty()) {
            n = "未命名文件";
        }
        return n.length() > 200 ? n.substring(n.length() - 200) : n;
    }

    public ImportResult importFile(String originalName, long size, byte[] content, CurrentPlanner planner, String sessionKey) {
        String fileName = safeFileName(originalName);
        String lower = fileName.toLowerCase(Locale.ROOT);
        boolean xlsx = lower.endsWith(".xlsx");
        boolean csv = lower.endsWith(".csv");
        Instant now = clock.instant();
        int versionBefore = versions.currentVersion();
        if (!xlsx && !csv) {
            return rejected(fileName, null, planner, now, "UNSUPPORTED_TYPE", List.of(), versionBefore);
        }
        if (size > ImportColumns.MAX_BYTES) {
            return rejected(fileName, null, planner, now, "TOO_LARGE", List.of(), versionBefore);
        }
        ZonedDateTime z = now.atZone(ZoneOffset.UTC);
        String key = String.format("imports/%04d/%02d/%s/%s", z.getYear(), z.getMonthValue(), UUID.randomUUID(), fileName);
        storage.put(key, content, xlsx ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" : "text/csv");

        ParsedFile parsed = ImportParser.parse(content, xlsx);
        if (parsed.rejected()) {
            ImportResult r = rejected(fileName, key, planner, now, parsed.rejectCode(), parsed.missingColumns(), versionBefore);
            log.info("导入未生效：{}", parsed.rejectCode());
            return r;
        }
        ImportValidator.Result v = ImportValidator.validate(parsed.rows(), repo.codes("store"), repo.codes("product"), repo.storeProducts());
        if (!v.errors().isEmpty()) {
            long id = tx.execute(s -> {
                long newId = repo.insert(fileName, key, planner, now, "REJECTED", "ROW_ERRORS", parsed.dataRowCount(),
                        v.errorRowCount(), v.errors().size(), versionBefore);
                repo.insertErrors(newId, v.errors());
                return newId;
            });
            log.info("导入未生效：{} 行有错，共 {} 个错误", v.errorRowCount(), v.errors().size());
            return new ImportResult(id, fileName, "REJECTED", "ROW_ERRORS", ImportMessages.message("ROW_ERRORS", List.of()), null, null,
                    parsed.dataRowCount(), v.errorRowCount(), v.errors().size(), v.errors(), null, null, null,
                    versionBefore, versionBefore, times.iso(now), planner.displayName(), null, false);
        }
        return afterValidation(fileName, key, parsed.dataRowCount(), v.rows(), planner, sessionKey, now);
    }

    /** 与现值比对的结果：changes 只含与现值不同的门店商品（BR-4）。 */
    record Diff(List<ImpactEstimator.Change> changes, int created, int updated, int unchanged) {
    }

    static Diff diff(List<ImportValidator.ValidRow> rows, Map<String, ParamValues> current) {
        List<ImpactEstimator.Change> changes = new ArrayList<>();
        int created = 0;
        int updated = 0;
        int unchanged = 0;
        for (ImportValidator.ValidRow r : rows) {
            ParamValues cur = current.get(r.storeCode() + "-" + r.productCode());
            if (cur != null && cur.equals(r.values())) {
                unchanged++;
                continue;
            }
            if (cur != null) {
                updated++;
            } else {
                created++;
            }
            changes.add(new ImpactEstimator.Change(r.storeCode(), r.productCode(), r.rowNo(), cur, r.values()));
        }
        return new Diff(changes, created, updated, unchanged);
    }

    private record Pending(long id, int base, Diff diff) {
    }

    /**
     * 校验全部通过之后（计划 5.6）：事务 A 比对现值，没有改动记“没有改动”；有改动记“未确认，未生效”并提交；
     * 然后在事务外读定时规则，事务 B（读已提交）锁导入记录、估算并保存预览。
     */
    private ImportResult afterValidation(String fileName, String key, int dataRows, List<ImportValidator.ValidRow> rows,
                                         CurrentPlanner planner, String sessionKey, Instant now) {
        Pending pending = tx.execute(s -> {
            int base = versions.currentVersion();
            Diff d = diff(rows, params.currentAll());
            long id = repo.insert(fileName, key, planner, now, d.changes().isEmpty() ? "NO_CHANGE" : "PENDING_CONFIRM", null, dataRows,
                    0, 0, base);
            repo.finish(id, d.changes().isEmpty() ? "NO_CHANGE" : "PENDING_CONFIRM", d.created(), d.updated(), d.unchanged(), null);
            return new Pending(id, base, d);
        });
        if (pending.diff().changes().isEmpty()) {
            log.info("导入没有改动");
            return noChange(pending.id(), fileName, dataRows, pending.diff().unchanged(), pending.base(), now, planner.displayName());
        }
        ScheduleService.ScheduleInfo sch = schedule.read(planner);
        return rc.execute(s -> {
            ImportRepository.Row rec = repo.lock(pending.id()).orElseThrow();
            if (!"PENDING_CONFIRM".equals(rec.status())) {
                return fromRecord(rec);
            }
            Diff d = pending.diff();
            Optional<PreviewService.ImportPreview> p = previews.createImportPreview(rec, pending.base(), d.changes(), d.created(),
                    d.updated(), d.unchanged(), planner, sessionKey, sch);
            log.info("导入校验通过，等待确认：修改 {}，新建 {}，相同 {}", d.updated(), d.created(), d.unchanged());
            return pendingResult(rec, pending.base(), d, p.orElse(null));
        });
    }

    private ImportResult noChange(long id, String fileName, int dataRows, int unchanged, int version, Instant at, String byName) {
        return new ImportResult(id, fileName, "NO_CHANGE", null, "没有改动", null, null, dataRows, 0, 0, List.of(),
                0, 0, unchanged, version, version, times.iso(at), byName, null, false);
    }

    private ImportResult pendingResult(ImportRepository.Row rec, int base, Diff d, PreviewService.ImportPreview preview) {
        return new ImportResult(rec.id(), rec.fileName(), "PENDING_CONFIRM", null,
                preview == null ? "暂时无法估算这次导入的影响，参数没有生效" : "校验全部通过，参数还没有生效，请查看影响后确认",
                null, null, rec.dataRowCount(), 0, 0, List.of(), d.created(), d.updated(), d.unchanged(), base, base,
                times.iso(rec.importedAt()), rec.importedByName(), preview, preview == null);
    }

    /** 记录已不是“未确认”（其间被取消）时按记录现状返回。 */
    private ImportResult fromRecord(ImportRepository.Row rec) {
        return new ImportResult(rec.id(), rec.fileName(), rec.status(), null, "这次导入已结束", null, null, rec.dataRowCount(), 0, 0,
                List.of(), rec.createdCount(), rec.updatedCount(), rec.unchangedCount(), rec.versionBefore(),
                rec.versionAfter() == null ? rec.versionBefore() : rec.versionAfter(), times.iso(rec.importedAt()), rec.importedByName(),
                null, false);
    }

    private ImportRepository.Row ownRecord(long importId, CurrentPlanner planner) {
        ImportRepository.Row rec = repo.findRow(importId).orElseThrow(ImportService::importNotFound);
        if (rec.importedById() == null || rec.importedById() != planner.id()) {
            throw importNotFound();
        }
        return rec;
    }

    private static ApiException importNotFound() {
        return ApiException.notFound("IMPORT_NOT_FOUND", "导入记录不存在");
    }

    private static ApiException notPending() {
        return ApiException.conflict("IMPORT_NOT_PENDING", "这次导入已结束，不能再查看影响");
    }

    /**
     * 重新查看影响 / 估算失败后重试（计划 3.3、5.6 第 3 步）：读回同一份已上传文件，按现有规则重新解析与校验，按最新参数重新比对、估算；
     * 这次导入此前未确认的预览置为已替代。网络读取（MinIO、PowerJob）都在事务之外。
     */
    public ImportResult rePreview(long importId, CurrentPlanner planner, String sessionKey) {
        ImportRepository.Row first = ownRecord(importId, planner);
        if (!"PENDING_CONFIRM".equals(first.status())) {
            throw notPending();
        }
        byte[] content = storage.get(first.objectKey());
        ParsedFile parsed = ImportParser.parse(content, first.fileName().toLowerCase(Locale.ROOT).endsWith(".xlsx"));
        ImportValidator.Result v = parsed.rejected() ? null
                : ImportValidator.validate(parsed.rows(), repo.codes("store"), repo.codes("product"), repo.storeProducts());
        ScheduleService.ScheduleInfo sch = schedule.read(planner);
        return rc.execute(s -> {
            ImportRepository.Row rec = repo.lock(importId).orElseThrow(ImportService::importNotFound);
            if (!"PENDING_CONFIRM".equals(rec.status())) {
                throw notPending();
            }
            previews.closePendingOfImport(importId, "SUPERSEDED");
            int base = versions.currentVersion();
            if (parsed.rejected()) {
                repo.reject(importId, parsed.rejectCode(), null, null);
                log.info("重新查看影响：导入未生效：{}", parsed.rejectCode());
                return new ImportResult(rec.id(), rec.fileName(), "REJECTED", parsed.rejectCode(),
                        ImportMessages.message(parsed.rejectCode(), parsed.missingColumns()), null, null, null, null, null, null,
                        null, null, null, base, base, times.iso(rec.importedAt()), rec.importedByName(), null, false);
            }
            if (!v.errors().isEmpty()) {
                repo.reject(importId, "ROW_ERRORS", v.errorRowCount(), v.errors().size());
                repo.insertErrors(importId, v.errors());
                log.info("重新查看影响：导入未生效：{} 行有错", v.errorRowCount());
                return new ImportResult(rec.id(), rec.fileName(), "REJECTED", "ROW_ERRORS", ImportMessages.message("ROW_ERRORS", List.of()),
                        null, null, parsed.dataRowCount(), v.errorRowCount(), v.errors().size(), v.errors(), null, null, null,
                        base, base, times.iso(rec.importedAt()), rec.importedByName(), null, false);
            }
            Diff d = diff(v.rows(), params.currentAll());
            if (d.changes().isEmpty()) {
                repo.finish(importId, "NO_CHANGE", 0, 0, d.unchanged(), null);
                repo.updatePending(importId, 0, 0, d.unchanged(), base);
                log.info("重新查看影响：没有改动");
                return noChange(rec.id(), rec.fileName(), parsed.dataRowCount(), d.unchanged(), base, rec.importedAt(),
                        rec.importedByName());
            }
            repo.updatePending(importId, d.created(), d.updated(), d.unchanged(), base);
            ImportRepository.Row updated = repo.findRow(importId).orElseThrow();
            Optional<PreviewService.ImportPreview> p = previews.createImportPreview(updated, base, d.changes(), d.created(), d.updated(),
                    d.unchanged(), planner, sessionKey, sch);
            log.info("重新查看影响：修改 {}，新建 {}，相同 {}", d.updated(), d.created(), d.unchanged());
            return pendingResult(updated, base, d, p.orElse(null));
        });
    }

    /** 取消导入（计划 3.3）：本人的“未确认”导入记录改为“已取消，未生效”，未确认的预览一并取消；已取消的再取消照常返回。 */
    public ImportRepository.ImportRecord cancel(long importId, CurrentPlanner planner) {
        return rc.execute(s -> {
            ImportRepository.Row rec = repo.lock(importId).orElseThrow(ImportService::importNotFound);
            if (rec.importedById() == null || rec.importedById() != planner.id()) {
                throw importNotFound();
            }
            if ("PENDING_CONFIRM".equals(rec.status())) {
                previews.closePendingOfImport(importId, "CANCELLED");
                repo.setStatus(importId, "CANCELLED");
                log.info("导入已取消");
            } else if (!"CANCELLED".equals(rec.status())) {
                throw ApiException.conflict("IMPORT_NOT_PENDING", "这次导入已结束，不能取消");
            }
            return repo.record(importId).orElseThrow();
        });
    }

    private ImportResult rejected(String fileName, String key, CurrentPlanner planner, Instant now, String code, List<String> missing,
                                  int versionBefore) {
        long id = repo.insert(fileName, key, planner, now, "REJECTED", code, null, null, null, versionBefore);
        return new ImportResult(id, fileName, "REJECTED", code, ImportMessages.message(code, missing),
                "MISSING_COLUMNS".equals(code) ? missing : null, ImportMessages.limit(code), null, null, null, null,
                null, null, null, versionBefore, versionBefore, times.iso(now), planner.displayName(), null, false);
    }
}

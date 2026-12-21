package com.storeplanning.invplan.paramimport;

import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.common.Times;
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
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 参数导入：先整体校验，全部通过才在参数版本锁下一次生效（计划 3.5）。 */
@Service
public class ImportService {
    private static final Logger log = LoggerFactory.getLogger(ImportService.class);
    private final ImportRepository repo;
    private final ParamRepository params;
    private final ParamVersionService versions;
    private final ObjectStorage storage;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Times times;

    public ImportService(ImportRepository repo, ParamRepository params, ParamVersionService versions, ObjectStorage storage,
                         TransactionTemplate tx, Clock clock, Times times) {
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

    public ImportResult importFile(String originalName, long size, byte[] content, CurrentPlanner planner) {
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
                    versionBefore, versionBefore, times.iso(now), planner.displayName());
        }
        return tx.execute(s -> apply(fileName, key, parsed.dataRowCount(), v.rows(), planner, now));
    }

    private ImportResult apply(String fileName, String key, int dataRows, List<ImportValidator.ValidRow> rows, CurrentPlanner planner, Instant now) {
        int before = versions.lockForWrite();
        int after = before + 1;
        long id = repo.insert(fileName, key, planner, now, "NO_CHANGE", null, dataRows, 0, 0, before);
        List<ParamRepository.Revision> revisions = new ArrayList<>();
        int created = 0;
        int updated = 0;
        int unchanged = 0;
        for (ImportValidator.ValidRow r : rows) {
            Optional<ParamValues> cur = params.currentForUpdate(r.storeCode(), r.productCode());
            if (cur.isPresent() && cur.get().equals(r.values())) {
                unchanged++;
                continue;
            }
            if (cur.isPresent()) {
                updated++;
            } else {
                created++;
            }
            revisions.add(new ParamRepository.Revision(r.storeCode(), r.productCode(), after, r.values(), cur.orElse(null),
                    planner.id(), planner.displayName(), now, "IMPORT", id, fileName, r.rowNo()));
        }
        if (revisions.isEmpty()) {
            repo.finish(id, "NO_CHANGE", 0, 0, unchanged, null);
            log.info("导入没有改动");
            return new ImportResult(id, fileName, "NO_CHANGE", null, "没有改动", null, null, dataRows, 0, 0, List.of(),
                    0, 0, unchanged, before, before, times.iso(now), planner.displayName());
        }
        params.insertRevisions(revisions);
        for (ParamRepository.Revision rv : revisions) {
            params.upsertCurrent(rv.storeCode(), rv.productCode(), rv.after(), after, planner.displayName(), now);
        }
        versions.createVersion(after, planner, "IMPORT", id, fileName + "，" + dataRows + " 行", now);
        repo.finish(id, "APPLIED", created, updated, unchanged, after);
        log.info("导入已生效：版本 {} → {}，新建 {}，修改 {}，相同 {}", before, after, created, updated, unchanged);
        return new ImportResult(id, fileName, "APPLIED", null, "导入成功，已一次生效", null, null, dataRows, 0, 0, List.of(),
                created, updated, unchanged, before, after, times.iso(now), planner.displayName());
    }

    private ImportResult rejected(String fileName, String key, CurrentPlanner planner, Instant now, String code, List<String> missing,
                                  int versionBefore) {
        long id = repo.insert(fileName, key, planner, now, "REJECTED", code, null, null, null, versionBefore);
        return new ImportResult(id, fileName, "REJECTED", code, ImportMessages.message(code, missing),
                "MISSING_COLUMNS".equals(code) ? missing : null, ImportMessages.limit(code), null, null, null, null,
                null, null, null, versionBefore, versionBefore, times.iso(now), planner.displayName());
    }
}

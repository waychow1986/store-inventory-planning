package com.storeplanning.invplan.param;

import com.storeplanning.invplan.common.PageResult;
import com.storeplanning.invplan.common.QueryParams;
import com.storeplanning.invplan.common.Times;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ParamRepository {
    private static final String BASE = " FROM store_product sp JOIN store s ON s.code = sp.store_code"
            + " JOIN product p ON p.code = sp.product_code"
            + " LEFT JOIN param_current pc ON pc.store_code = sp.store_code AND pc.product_code = sp.product_code";
    private static final String COLS = "SELECT sp.store_code, s.name, sp.product_code, p.name, pc.safety_days, pc.cycle_days, pc.moq,"
            + " pc.last_version_no, pc.updated_by_name, pc.updated_at";
    private final JdbcTemplate jdbc;
    private final Times times;

    public ParamRepository(JdbcTemplate jdbc, Times times) {
        this.jdbc = jdbc;
        this.times = times;
    }

    public static String likePattern(String keyword) {
        return "%" + keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    public PageResult<ParamItem> list(String storeCode, String keyword, String status, QueryParams.Paging paging) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (storeCode != null) {
            where.append(" AND sp.store_code = ?");
            args.add(storeCode);
        }
        if (keyword != null) {
            where.append(" AND (LOWER(p.code) LIKE LOWER(?) OR p.name LIKE ?)");
            String like = likePattern(keyword);
            args.add(like);
            args.add(like);
        }
        if ("CONFIGURED".equals(status)) {
            where.append(" AND pc.store_code IS NOT NULL");
        } else if ("MISSING".equals(status)) {
            where.append(" AND pc.store_code IS NULL");
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + BASE + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(paging.size());
        pageArgs.add(paging.offset());
        List<ParamItem> items = jdbc.query(COLS + BASE + where + " ORDER BY sp.store_code, sp.product_code LIMIT ? OFFSET ?",
                (rs, i) -> map(rs), pageArgs.toArray());
        return new PageResult<>(items, total == null ? 0 : total, paging.page(), paging.size());
    }

    public Optional<ParamItem> find(String storeCode, String productCode) {
        return jdbc.query(COLS + BASE + " WHERE sp.store_code = ? AND sp.product_code = ?", (rs, i) -> map(rs), storeCode, productCode)
                .stream().findFirst();
    }

    private ParamItem map(ResultSet rs) throws SQLException {
        int sd = rs.getInt(5);
        boolean missing = rs.wasNull();
        Timestamp at = rs.getTimestamp(10);
        return new ParamItem(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), missing,
                missing ? null : sd, missing ? null : rs.getInt(6), missing ? null : rs.getInt(7),
                missing ? null : rs.getInt(8), rs.getString(9), at == null ? null : times.iso(at));
    }

    /** 读现值（不加锁）。 */
    public Optional<ParamValues> current(String storeCode, String productCode) {
        return jdbc.query("SELECT safety_days, cycle_days, moq FROM param_current WHERE store_code = ? AND product_code = ?",
                (rs, i) -> new ParamValues(rs.getInt(1), rs.getInt(2), rs.getInt(3)), storeCode, productCode).stream().findFirst();
    }

    /** 读全部现值（不加锁），键为 “门店编码-商品编码”。 */
    public Map<String, ParamValues> currentAll() {
        Map<String, ParamValues> out = new HashMap<>();
        jdbc.query("SELECT store_code, product_code, safety_days, cycle_days, moq FROM param_current", rs -> {
            out.put(rs.getString(1) + "-" + rs.getString(2), new ParamValues(rs.getInt(3), rs.getInt(4), rs.getInt(5)));
        });
        return out;
    }

    /** 读现值（加行锁，须在版本锁之后调用）。 */
    public Optional<ParamValues> currentForUpdate(String storeCode, String productCode) {
        return jdbc.query("SELECT safety_days, cycle_days, moq FROM param_current WHERE store_code = ? AND product_code = ? FOR UPDATE",
                (rs, i) -> new ParamValues(rs.getInt(1), rs.getInt(2), rs.getInt(3)), storeCode, productCode).stream().findFirst();
    }

    public record Revision(String storeCode, String productCode, int versionNo, ParamValues after, ParamValues before,
                           Long changedById, String changedByName, Instant changedAt, String sourceType,
                           Long importId, String importFileName, Integer importRowNo) {
    }

    public void insertRevisions(List<Revision> revisions) {
        jdbc.batchUpdate("INSERT INTO param_revision (store_code, product_code, version_no, safety_days, cycle_days, moq,"
                        + " before_safety_days, before_cycle_days, before_moq, changed_by_id, changed_by_name, changed_at, source_type,"
                        + " import_id, import_file_name, import_row_no) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                revisions.stream().map(r -> new Object[] {r.storeCode(), r.productCode(), r.versionNo(),
                        r.after() == null ? null : r.after().safetyDays(), r.after() == null ? null : r.after().cycleDays(),
                        r.after() == null ? null : r.after().moq(),
                        r.before() == null ? null : r.before().safetyDays(), r.before() == null ? null : r.before().cycleDays(),
                        r.before() == null ? null : r.before().moq(), r.changedById(), r.changedByName(),
                        Timestamp.from(r.changedAt()), r.sourceType(), r.importId(), r.importFileName(), r.importRowNo()}).toList());
    }

    public void upsertCurrent(String storeCode, String productCode, ParamValues v, int versionNo, String byName, Instant at) {
        jdbc.update("INSERT INTO param_current (store_code, product_code, safety_days, cycle_days, moq, last_version_no, updated_by_name, updated_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE safety_days = VALUES(safety_days),"
                        + " cycle_days = VALUES(cycle_days), moq = VALUES(moq), last_version_no = VALUES(last_version_no),"
                        + " updated_by_name = VALUES(updated_by_name), updated_at = VALUES(updated_at)",
                storeCode, productCode, v.safetyDays(), v.cycleDays(), v.moq(), versionNo, byName, Timestamp.from(at));
    }

    public void deleteCurrent(String storeCode, String productCode) {
        jdbc.update("DELETE FROM param_current WHERE store_code = ? AND product_code = ?", storeCode, productCode);
    }

    public record HistoryValues(Integer safetyDays, Integer cycleDays, Integer moq) {
    }

    public record HistoryEntry(String changedAt, String changedByName, String sourceType, String importFileName,
                               Integer importRowNo, int versionNo, HistoryValues before, HistoryValues after, FirstUseResolver.FirstUse firstUse) {
    }

    /**
     * 修改历史（只含单条保存与导入，按时间倒序）；每条带“首次用上的批次”（BR-6，计划 5.4）：由该门店商品的全部修订
     * （含测试恢复，它同样改变现行参数）与非跳过批次的锁定版本推出，不新增写入。
     */
    public List<HistoryEntry> history(String storeCode, String productCode) {
        List<Integer> allVersions = jdbc.queryForList("SELECT version_no FROM param_revision WHERE store_code = ? AND product_code = ?"
                + " ORDER BY version_no", Integer.class, storeCode, productCode);
        int minVersion = allVersions.isEmpty() ? 0 : allVersions.get(0);
        List<FirstUseResolver.Batch> batches = jdbc.query("SELECT id, batch_no, status, param_version_no FROM calc_batch"
                        + " WHERE status <> 'SKIPPED' AND param_version_no IS NOT NULL AND param_version_no >= ? ORDER BY id",
                (rs, i) -> new FirstUseResolver.Batch(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4)), minVersion);
        return jdbc.query("SELECT changed_at, changed_by_name, source_type, import_file_name, import_row_no, version_no,"
                        + " before_safety_days, before_cycle_days, before_moq, safety_days, cycle_days, moq FROM param_revision"
                        + " WHERE store_code = ? AND product_code = ? AND source_type IN ('SINGLE', 'IMPORT')"
                        + " ORDER BY changed_at DESC, id DESC",
                (rs, i) -> {
                    int rowNo = rs.getInt(5);
                    Integer importRow = rs.wasNull() ? null : rowNo;
                    int bs = rs.getInt(7);
                    HistoryValues before = rs.wasNull() ? null : new HistoryValues(bs, rs.getInt(8), rs.getInt(9));
                    HistoryValues after = new HistoryValues(rs.getInt(10), rs.getInt(11), rs.getInt(12));
                    int v = rs.getInt(6);
                    return new HistoryEntry(times.iso(rs.getTimestamp(1)), rs.getString(2), rs.getString(3), rs.getString(4),
                            importRow, v, before, after, FirstUseResolver.resolve(v, allVersions, batches));
                }, storeCode, productCode);
    }

    public record VersionInfo(int versionNo, String createdAt, String createdByName, String sourceType, String sourceSummary) {
    }

    public VersionInfo versionInfo(int versionNo) {
        return jdbc.query("SELECT version_no, created_at, created_by_name, source_type, source_summary FROM param_version WHERE version_no = ?",
                (rs, i) -> new VersionInfo(rs.getInt(1), times.iso(rs.getTimestamp(2)), rs.getString(3), rs.getString(4), rs.getString(5)),
                versionNo).stream().findFirst().orElse(new VersionInfo(versionNo, null, null, null, null));
    }

    public boolean storeExists(String code) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM store WHERE code = ?", Integer.class, code);
        return n != null && n > 0;
    }
}

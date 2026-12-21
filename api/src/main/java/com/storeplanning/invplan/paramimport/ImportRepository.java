package com.storeplanning.invplan.paramimport;

import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.common.Times;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class ImportRepository {
    private final JdbcTemplate jdbc;
    private final Times times;

    public ImportRepository(JdbcTemplate jdbc, Times times) {
        this.jdbc = jdbc;
        this.times = times;
    }

    public Set<String> codes(String table) {
        return new HashSet<>(jdbc.queryForList("SELECT code FROM " + ("store".equals(table) ? "store" : "product"), String.class));
    }

    public Set<String> storeProducts() {
        return new HashSet<>(jdbc.query("SELECT store_code, product_code FROM store_product", (rs, i) -> rs.getString(1) + "-" + rs.getString(2)));
    }

    public long insert(String fileName, String objectKey, CurrentPlanner p, Instant at, String status, String rejectCode,
                       Integer dataRows, Integer errorRows, Integer errorCount, int versionBefore) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("INSERT INTO param_import (file_name, object_key, imported_by_id, imported_by_name,"
                    + " imported_at, status, reject_code, data_row_count, error_row_count, error_count, version_before)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, fileName);
            ps.setString(2, objectKey);
            ps.setLong(3, p.id());
            ps.setString(4, p.displayName());
            ps.setTimestamp(5, Timestamp.from(at));
            ps.setString(6, status);
            ps.setString(7, rejectCode);
            ps.setObject(8, dataRows);
            ps.setObject(9, errorRows);
            ps.setObject(10, errorCount);
            ps.setInt(11, versionBefore);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    public void finish(long id, String status, int created, int updated, int unchanged, Integer versionAfter) {
        jdbc.update("UPDATE param_import SET status = ?, created_count = ?, updated_count = ?, unchanged_count = ?, version_after = ? WHERE id = ?",
                status, created, updated, unchanged, versionAfter, id);
    }

    /** 导入记录（确认、取消、重新查看影响时读取或加锁）。 */
    public record Row(long id, String fileName, String objectKey, Long importedById, String importedByName, Instant importedAt,
                      String status, Integer dataRowCount, Integer createdCount, Integer updatedCount, Integer unchangedCount,
                      int versionBefore, Integer versionAfter) {
    }

    private static final String ROW_COLS = "SELECT id, file_name, object_key, imported_by_id, imported_by_name, imported_at, status,"
            + " data_row_count, created_count, updated_count, unchanged_count, version_before, version_after FROM param_import WHERE id = ?";

    private static Row mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Row(rs.getLong(1), rs.getString(2), rs.getString(3), (Long) rs.getObject(4), rs.getString(5),
                rs.getTimestamp(6).toInstant(), rs.getString(7), (Integer) rs.getObject(8), (Integer) rs.getObject(9),
                (Integer) rs.getObject(10), (Integer) rs.getObject(11), rs.getInt(12), (Integer) rs.getObject(13));
    }

    public Optional<Row> findRow(long id) {
        return jdbc.query(ROW_COLS, (rs, i) -> mapRow(rs), id).stream().findFirst();
    }

    /** 按主键锁导入记录（读已提交事务内，计划 5.3）。 */
    public Optional<Row> lock(long id) {
        return jdbc.query(ROW_COLS + " FOR UPDATE", (rs, i) -> mapRow(rs), id).stream().findFirst();
    }

    public void setStatus(long id, String status) {
        jdbc.update("UPDATE param_import SET status = ? WHERE id = ?", status, id);
    }

    /** 重新查看影响：同一导入记录按最新参数更新条数与比对时的版本（A-5）。 */
    public void updatePending(long id, int created, int updated, int unchanged, int versionBefore) {
        jdbc.update("UPDATE param_import SET created_count = ?, updated_count = ?, unchanged_count = ?, version_before = ? WHERE id = ?",
                created, updated, unchanged, versionBefore, id);
    }

    public void reject(long id, String rejectCode, Integer errorRows, Integer errorCount) {
        jdbc.update("UPDATE param_import SET status = 'REJECTED', reject_code = ?, error_row_count = ?, error_count = ? WHERE id = ?",
                rejectCode, errorRows, errorCount, id);
    }

    public Optional<ImportRecord> record(long id) {
        return jdbc.query("SELECT id, imported_at, imported_by_name, file_name, status, version_after, error_row_count, reject_code, data_row_count"
                        + " FROM param_import WHERE id = ?",
                (rs, i) -> new ImportRecord(rs.getLong(1), times.iso(rs.getTimestamp(2)), rs.getString(3), rs.getString(4),
                        rs.getString(5), (Integer) rs.getObject(6), (Integer) rs.getObject(7), rs.getString(8), (Integer) rs.getObject(9)),
                id).stream().findFirst();
    }

    public void insertErrors(long importId, List<ImportError> errors) {
        jdbc.batchUpdate("INSERT INTO param_import_error (import_id, row_no, store_code, product_code, column_name, reason, raw_value)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?)",
                errors.stream().map(e -> new Object[] {importId, e.rowNo(), cut(e.storeCode(), 64), cut(e.productCode(), 64),
                        e.column(), cut(e.reason(), 255), cut(e.rawValue(), 255)}).toList());
    }

    static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    public record ImportRecord(long id, String importedAt, String importedByName, String fileName, String status,
                               Integer versionAfter, Integer errorRowCount, String rejectCode, Integer dataRowCount) {
    }

    public List<ImportRecord> recent(int limit) {
        return jdbc.query("SELECT id, imported_at, imported_by_name, file_name, status, version_after, error_row_count, reject_code, data_row_count"
                        + " FROM param_import ORDER BY imported_at DESC, id DESC LIMIT ?",
                (rs, i) -> new ImportRecord(rs.getLong(1), times.iso(rs.getTimestamp(2)), rs.getString(3), rs.getString(4),
                        rs.getString(5), (Integer) rs.getObject(6), (Integer) rs.getObject(7), rs.getString(8), (Integer) rs.getObject(9)),
                limit);
    }

    public Optional<Map<String, Object>> find(long id) {
        return jdbc.queryForList("SELECT id, file_name, error_count FROM param_import WHERE id = ?", id).stream().findFirst();
    }

    public List<ImportError> errors(long importId) {
        return jdbc.query("SELECT row_no, store_code, product_code, column_name, reason, raw_value FROM param_import_error"
                        + " WHERE import_id = ? ORDER BY id",
                (rs, i) -> new ImportError(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6)),
                importId);
    }
}

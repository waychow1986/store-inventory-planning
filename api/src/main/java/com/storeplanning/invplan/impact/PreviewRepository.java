package com.storeplanning.invplan.impact;

import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.common.PageResult;
import com.storeplanning.invplan.common.QueryParams;
import com.storeplanning.invplan.param.ParamValues;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 影响预览与明细（param_preview、param_preview_item）。 */
@Repository
public class PreviewRepository {
    private static final String COLS = "SELECT id, kind, status, planner_id, planner_name, session_key, base_version, import_id,"
            + " store_code, product_code, compare_batch_id, created_at, result_json FROM param_preview";
    private static final String ITEM_COLS = "SELECT i.store_code, st.name, i.product_code, p.name, i.row_no, i.before_safety_days,"
            + " i.before_cycle_days, i.before_moq, i.safety_days, i.cycle_days, i.moq, i.in_batch, i.batch_safety_days, i.batch_cycle_days,"
            + " i.batch_moq, i.current_stock, i.suggested_stock_before, i.suggested_stock_after, i.qty_before, i.qty_after, i.qty_changed,"
            + " i.suggestion_status FROM param_preview_item i JOIN store st ON st.code = i.store_code JOIN product p ON p.code = i.product_code";
    private final JdbcTemplate jdbc;

    public PreviewRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record PreviewRow(String id, String kind, String status, long plannerId, String plannerName, String sessionKey,
                             int baseVersion, Long importId, String storeCode, String productCode, Long compareBatchId,
                             Instant createdAt, String resultJson) {
    }

    private static PreviewRow map(ResultSet rs) throws SQLException {
        return new PreviewRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getString(5), rs.getString(6),
                rs.getInt(7), (Long) rs.getObject(8), rs.getString(9), rs.getString(10), (Long) rs.getObject(11),
                rs.getTimestamp(12).toInstant(), rs.getString(13));
    }

    public void insert(String id, String kind, CurrentPlanner planner, String sessionKey, int baseVersion, Long importId,
                       String storeCode, String productCode, Long compareBatchId, Instant createdAt) {
        jdbc.update("INSERT INTO param_preview (id, kind, status, planner_id, planner_name, session_key, base_version, import_id,"
                        + " store_code, product_code, compare_batch_id, created_at) VALUES (?, ?, 'PENDING', ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, kind, planner.id(), planner.displayName(), sessionKey, baseVersion, importId, storeCode, productCode, compareBatchId,
                Timestamp.from(createdAt));
    }

    private static Integer v(ParamValues p, int i) {
        if (p == null) {
            return null;
        }
        return switch (i) {
            case 0 -> p.safetyDays();
            case 1 -> p.cycleDays();
            default -> p.moq();
        };
    }

    public void insertItems(String previewId, List<ImpactItem> items) {
        jdbc.batchUpdate("INSERT INTO param_preview_item (preview_id, store_code, product_code, row_no, before_safety_days, before_cycle_days,"
                        + " before_moq, safety_days, cycle_days, moq, in_batch, batch_safety_days, batch_cycle_days, batch_moq, current_stock,"
                        + " suggested_stock_before, suggested_stock_after, qty_before, qty_after, qty_changed, suggestion_status)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                items.stream().map(i -> new Object[] {previewId, i.storeCode(), i.productCode(), i.rowNo(), v(i.before(), 0),
                        v(i.before(), 1), v(i.before(), 2), v(i.after(), 0), v(i.after(), 1), v(i.after(), 2), i.inBatch(),
                        v(i.batchParams(), 0), v(i.batchParams(), 1), v(i.batchParams(), 2), i.currentStock(), i.suggestedStockBefore(),
                        i.suggestedStockAfter(), i.qtyBefore(), i.qtyAfter(), i.qtyChanged(), i.suggestionStatus()}).toList());
    }

    public Optional<PreviewRow> find(String id) {
        return jdbc.query(COLS + " WHERE id = ?", (rs, i) -> map(rs), id).stream().findFirst();
    }

    /** 按主键锁预览行（读已提交事务内，计划 5.3）。 */
    public Optional<PreviewRow> lock(String id) {
        return jdbc.query(COLS + " WHERE id = ? FOR UPDATE", (rs, i) -> map(rs), id).stream().findFirst();
    }

    /** 锁这次导入的全部预览行（须先持有导入记录锁；读已提交下只锁命中的行）。 */
    public List<PreviewRow> lockByImport(long importId) {
        return jdbc.query(COLS + " WHERE import_id = ? FOR UPDATE", (rs, i) -> map(rs), importId);
    }

    public void decide(String id, String status, Instant at) {
        jdbc.update("UPDATE param_preview SET status = ?, decided_at = ? WHERE id = ?", status, Timestamp.from(at), id);
    }

    public void confirm(String id, Instant at, int versionAfter, String resultJson) {
        jdbc.update("UPDATE param_preview SET status = 'CONFIRMED', decided_at = ?, version_after = ?, result_json = ? WHERE id = ?",
                Timestamp.from(at), versionAfter, resultJson, id);
    }

    private static ParamValues values(ResultSet rs, int col) throws SQLException {
        int a = rs.getInt(col);
        if (rs.wasNull()) {
            return null;
        }
        return new ParamValues(a, rs.getInt(col + 1), rs.getInt(col + 2));
    }

    private static Integer integer(ResultSet rs, int col) throws SQLException {
        return (Integer) rs.getObject(col);
    }

    private static ImpactItem mapItem(ResultSet rs) throws SQLException {
        Integer before = integer(rs, 19);
        Integer after = integer(rs, 20);
        return new ImpactItem(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), integer(rs, 5), values(rs, 6),
                values(rs, 9), rs.getBoolean(12), values(rs, 13), integer(rs, 16), integer(rs, 17), integer(rs, 18), before, after,
                before == null || after == null ? null : after - before, rs.getBoolean(21), rs.getString(22));
    }

    public List<ImpactItem> items(String previewId) {
        return jdbc.query(ITEM_COLS + " WHERE i.preview_id = ? ORDER BY i.store_code, i.product_code", (rs, i) -> mapItem(rs), previewId);
    }

    public PageResult<ImpactItem> page(String previewId, String storeCode, boolean changedOnly, QueryParams.Paging paging) {
        StringBuilder w = new StringBuilder(" WHERE i.preview_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(previewId);
        if (storeCode != null) {
            w.append(" AND i.store_code = ?");
            args.add(storeCode);
        }
        if (changedOnly) {
            w.append(" AND i.qty_changed = TRUE");
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM param_preview_item i" + w, Long.class, args.toArray());
        args.add(paging.size());
        args.add(paging.offset());
        List<ImpactItem> items = jdbc.query(ITEM_COLS + w + " ORDER BY i.store_code, i.product_code LIMIT ? OFFSET ?",
                (rs, i) -> mapItem(rs), args.toArray());
        return new PageResult<>(items, total == null ? 0 : total, paging.page(), paging.size());
    }
}

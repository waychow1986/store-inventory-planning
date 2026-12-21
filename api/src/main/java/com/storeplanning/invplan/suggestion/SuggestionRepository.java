package com.storeplanning.invplan.suggestion;

import com.storeplanning.invplan.common.PageResult;
import com.storeplanning.invplan.common.QueryParams;
import com.storeplanning.invplan.common.Times;
import com.storeplanning.invplan.param.ParamRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SuggestionRepository {
    private static final String COLS = "SELECT s.id, b.batch_no, s.store_code, st.name, s.product_code, p.name, s.current_stock,"
            + " s.forecast_from, s.forecast_to, s.forecast_sum, s.avg_daily_demand, s.safety_days, s.cycle_days, s.moq,"
            + " s.suggested_stock, s.suggested_qty, s.moq_applied, s.adjusted_qty, s.status, s.confirmed_qty, s.confirmed_by_name, s.confirmed_at";
    private static final String FROM = " FROM suggestion s JOIN calc_batch b ON b.id = s.batch_id JOIN store st ON st.code = s.store_code"
            + " JOIN product p ON p.code = s.product_code";
    private final JdbcTemplate jdbc;
    private final Times times;

    public SuggestionRepository(JdbcTemplate jdbc, Times times) {
        this.jdbc = jdbc;
        this.times = times;
    }

    private SuggestionDto map(ResultSet rs) throws SQLException {
        Timestamp cat = rs.getTimestamp(22);
        BigDecimal avg = rs.getBigDecimal(11).setScale(2, RoundingMode.HALF_UP);
        return new SuggestionDto(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
                rs.getInt(7), rs.getDate(8).toLocalDate().toString(), rs.getDate(9).toLocalDate().toString(), rs.getInt(10),
                avg.toPlainString(), rs.getInt(12), rs.getInt(13), rs.getInt(14), rs.getInt(15), rs.getInt(16), rs.getBoolean(17),
                (Integer) rs.getObject(18), rs.getString(19), (Integer) rs.getObject(20), rs.getString(21), cat == null ? null : times.iso(cat));
    }

    private String where(SuggestionFilter f, List<Object> args) {
        StringBuilder w = new StringBuilder(" WHERE s.batch_id = ?");
        args.add(f.batchId());
        if (f.storeCode() != null) {
            w.append(" AND s.store_code = ?");
            args.add(f.storeCode());
        }
        if (f.keyword() != null) {
            w.append(" AND (LOWER(s.product_code) LIKE LOWER(?) OR p.name LIKE ?)");
            String like = ParamRepository.likePattern(f.keyword());
            args.add(like);
            args.add(like);
        }
        if (f.status() != null) {
            w.append(" AND s.status = ?");
            args.add(f.status());
        }
        return w.toString();
    }

    /** 页面列表与导出共用同一查询（同批、同条件、同排序）。 */
    public PageResult<SuggestionDto> page(SuggestionFilter f, QueryParams.Paging paging) {
        List<Object> args = new ArrayList<>();
        String w = where(f, args);
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + FROM + w, Long.class, args.toArray());
        args.add(paging.size());
        args.add(paging.offset());
        List<SuggestionDto> items = jdbc.query(COLS + FROM + w + " ORDER BY s.store_code, s.product_code LIMIT ? OFFSET ?",
                (rs, i) -> map(rs), args.toArray());
        return new PageResult<>(items, total == null ? 0 : total, paging.page(), paging.size());
    }

    public List<SuggestionDto> all(SuggestionFilter f) {
        List<Object> args = new ArrayList<>();
        String w = where(f, args);
        return jdbc.query(COLS + FROM + w + " ORDER BY s.store_code, s.product_code", (rs, i) -> map(rs), args.toArray());
    }

    public Optional<SuggestionDto> find(long id) {
        return jdbc.query(COLS + FROM + " WHERE s.id = ?", (rs, i) -> map(rs), id).stream().findFirst();
    }

    public record Locked(long id, long batchId, String status, int suggestedQty, Integer adjustedQty, int moq) {
        public int currentQty() {
            return adjustedQty != null ? adjustedQty : suggestedQty;
        }
    }

    public Optional<Locked> lock(long id) {
        return jdbc.query("SELECT id, batch_id, status, suggested_qty, adjusted_qty, moq FROM suggestion WHERE id = ? FOR UPDATE",
                (rs, i) -> new Locked(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getInt(4), (Integer) rs.getObject(5), rs.getInt(6)),
                id).stream().findFirst();
    }

    public Map<String, Object> counts(long batchId) {
        return jdbc.queryForMap("SELECT COUNT(*) total, COALESCE(SUM(suggested_qty > 0), 0) need, COALESCE(SUM(status = 'PENDING'), 0) pending,"
                + " COALESCE(SUM(status = 'ADJUSTED'), 0) adjusted, COALESCE(SUM(status = 'CONFIRMED'), 0) confirmed FROM suggestion WHERE batch_id = ?",
                batchId);
    }

    public record Adjustment(String adjustedAt, String adjustedByName, int beforeQty, int afterQty) {
    }

    public List<Adjustment> adjustments(long id) {
        return jdbc.query("SELECT adjusted_at, adjusted_by_name, before_qty, after_qty FROM suggestion_adjustment WHERE suggestion_id = ?"
                        + " ORDER BY adjusted_at DESC, id DESC",
                (rs, i) -> new Adjustment(times.iso(rs.getTimestamp(1)), rs.getString(2), rs.getInt(3), rs.getInt(4)), id);
    }
}

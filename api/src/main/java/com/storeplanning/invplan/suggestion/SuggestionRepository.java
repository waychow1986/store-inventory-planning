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
                (Integer) rs.getObject(18), rs.getString(19), (Integer) rs.getObject(20), rs.getString(21), cat == null ? null : times.iso(cat), null);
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
        if (f.reviewAfterVersion() != null) {
            w.append(" AND ").append(REVIEW_CONDITION);
            args.add(f.reviewAfterVersion());
        }
        return w.toString();
    }

    /** 复核标记条件（BR-7，计划 5.5）：已确认，且该门店商品在该批锁定版本之后有过单条或导入修订。 */
    static final String REVIEW_CONDITION = "s.status = 'CONFIRMED' AND EXISTS (SELECT 1 FROM param_revision r WHERE r.store_code = s.store_code"
            + " AND r.product_code = s.product_code AND r.version_no > ? AND r.source_type IN ('SINGLE', 'IMPORT'))";

    public int reviewCount(long batchId, int batchVersion) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM suggestion s WHERE s.batch_id = ? AND " + REVIEW_CONDITION, Integer.class,
                batchId, batchVersion);
        return n == null ? 0 : n;
    }

    /**
     * 给一页建议补上复核说明（只对最近成功批次调用）：已确认、且之后有过修订的，取版本号大于 batchVersion 的最新一条单条或导入修订，
     * 并比较现值与该批所用参数是否相同（R10）。
     */
    public List<SuggestionDto> withReview(List<SuggestionDto> items, int batchVersion) {
        List<SuggestionDto> confirmed = items.stream().filter(i -> SuggestionStatus.CONFIRMED.equals(i.status())).toList();
        if (confirmed.isEmpty()) {
            return items;
        }
        Map<String, ReviewInfo.LatestChange> latest = new java.util.HashMap<>();
        jdbc.query("SELECT store_code, product_code, version_no, changed_at, changed_by_name, source_type, import_file_name, import_row_no"
                + " FROM param_revision WHERE version_no > ? AND source_type IN ('SINGLE', 'IMPORT') ORDER BY version_no", rs -> {
                    int row = rs.getInt(8);
                    Integer rowNo = rs.wasNull() ? null : row;
                    latest.put(rs.getString(1) + "-" + rs.getString(2), new ReviewInfo.LatestChange(rs.getInt(3), times.iso(rs.getTimestamp(4)),
                            rs.getString(5), rs.getString(6), rs.getString(7), rowNo));
                }, batchVersion);
        if (latest.isEmpty()) {
            return items;
        }
        Map<String, int[]> current = new java.util.HashMap<>();
        jdbc.query("SELECT store_code, product_code, safety_days, cycle_days, moq FROM param_current", rs -> {
            current.put(rs.getString(1) + "-" + rs.getString(2), new int[] {rs.getInt(3), rs.getInt(4), rs.getInt(5)});
        });
        List<SuggestionDto> out = new ArrayList<>(items.size());
        for (SuggestionDto i : items) {
            String k = i.storeCode() + "-" + i.productCode();
            ReviewInfo.LatestChange lc = latest.get(k);
            if (!SuggestionStatus.CONFIRMED.equals(i.status()) || lc == null) {
                out.add(i);
                continue;
            }
            int[] cur = current.get(k);
            boolean same = cur != null && cur[0] == i.safetyDays() && cur[1] == i.cycleDays() && cur[2] == i.moq();
            out.add(i.withReview(new ReviewInfo(batchVersion, lc, same)));
        }
        return out;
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

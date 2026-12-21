package com.storeplanning.invplan.param;

import com.storeplanning.invplan.auth.CurrentPlanner;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 参数版本：版本头（锁）、版本记录、任意版本的还原与统计。 */
@Service
public class ParamVersionService {
    private final JdbcTemplate jdbc;

    public ParamVersionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int currentVersion() {
        Integer v = jdbc.queryForObject("SELECT current_version FROM param_head WHERE id = 1", Integer.class);
        return v == null ? 0 : v;
    }

    /** 在事务内对版本头加写锁并返回当前版本号。 */
    public int lockForWrite() {
        Integer v = jdbc.queryForObject("SELECT current_version FROM param_head WHERE id = 1 FOR UPDATE", Integer.class);
        return v == null ? 0 : v;
    }

    /** 在事务内对版本头加共享锁并返回当前版本号（批次创建时使用）。 */
    public int lockShared() {
        Integer v = jdbc.queryForObject("SELECT current_version FROM param_head WHERE id = 1 LOCK IN SHARE MODE", Integer.class);
        return v == null ? 0 : v;
    }

    public long createdAtMillis(int versionNo) {
        java.sql.Timestamp t = jdbc.query("SELECT created_at FROM param_version WHERE version_no = ?",
                rs -> rs.next() ? rs.getTimestamp(1) : null, versionNo);
        return t == null ? 0L : t.getTime();
    }

    public void createVersion(int versionNo, CurrentPlanner planner, String sourceType, Long importId, String summary, Instant now) {
        jdbc.update("INSERT INTO param_version (version_no, created_at, created_by_id, created_by_name, source_type, import_id, source_summary)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?)",
                versionNo, Timestamp.from(now), planner == null ? null : planner.id(),
                planner == null ? "系统" : planner.displayName(), sourceType, importId, truncate(summary, 255));
        jdbc.update("UPDATE param_head SET current_version = ? WHERE id = 1", versionNo);
    }

    static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private static final String LATEST_REVISION_SQL =
            "SELECT r.store_code, r.product_code, r.safety_days, r.cycle_days, r.moq FROM param_revision r"
                    + " JOIN (SELECT store_code, product_code, MAX(version_no) v FROM param_revision WHERE version_no <= ?"
                    + " GROUP BY store_code, product_code) m"
                    + " ON r.store_code = m.store_code AND r.product_code = m.product_code AND r.version_no = m.v"
                    + " JOIN store_product sp ON sp.store_code = r.store_code AND sp.product_code = r.product_code";

    /** 还原版本 N 的全部参数（键为 “门店编码-商品编码”）：每个门店商品取 version_no ≤ N 的最新修订，值为空表示缺少参数。 */
    public Map<String, ParamValues> loadVersion(int versionNo) {
        Map<String, ParamValues> out = new HashMap<>();
        jdbc.query(LATEST_REVISION_SQL, rs -> {
            int sd = rs.getInt(3);
            if (rs.wasNull()) {
                return;
            }
            out.put(rs.getString(1) + "-" + rs.getString(2), new ParamValues(sd, rs.getInt(4), rs.getInt(5)));
        }, versionNo);
        return out;
    }

    public record Stats(int totalCount, int configuredCount, int missingCount) {
    }

    /** 参数页统计、触发确认框、批次创建共用：以 store_product 为全集，统计版本 N 中有参数的门店商品数。 */
    public Stats countFor(int versionNo) {
        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM store_product", Integer.class);
        Integer configured = jdbc.queryForObject(
                "SELECT COUNT(*) FROM (" + LATEST_REVISION_SQL + ") x WHERE x.safety_days IS NOT NULL", Integer.class, versionNo);
        int t = total == null ? 0 : total;
        int c = configured == null ? 0 : configured;
        return new Stats(t, c, t - c);
    }
}

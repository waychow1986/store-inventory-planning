package com.storeplanning.invplan.batch;

import com.storeplanning.invplan.common.Times;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class BatchRepository {
    static final String COLS = "SELECT id, batch_no, trigger_type, triggered_by_id, triggered_by_name, status, started_at, completed_at,"
            + " calc_date, param_version_no, missing_param_count, participating_count, suggestion_count, failure_code,"
            + " skipped_because_batch_no FROM calc_batch";
    private final JdbcTemplate jdbc;

    public BatchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    static BatchRow map(ResultSet rs) throws SQLException {
        Timestamp done = rs.getTimestamp(8);
        Date cd = rs.getDate(9);
        return new BatchRow(rs.getLong(1), rs.getString(2), rs.getString(3), (Long) rs.getObject(4), rs.getString(5), rs.getString(6),
                rs.getTimestamp(7).toInstant(), done == null ? null : done.toInstant(), cd == null ? null : cd.toLocalDate(),
                (Integer) rs.getObject(10), (Integer) rs.getObject(11), (Integer) rs.getObject(12), (Integer) rs.getObject(13),
                rs.getString(14), rs.getString(15));
    }

    public void lockTrigger() {
        jdbc.queryForObject("SELECT id FROM calc_trigger_lock WHERE id = 1 FOR UPDATE", Integer.class);
    }

    /** 30 分钟超时判定：当前时间与截止时间都由应用按 UTC 传入。 */
    public int failTimedOut(Instant now, Duration timeout) {
        return jdbc.update("UPDATE calc_batch SET status = 'FAILED', failure_code = 'TIMEOUT', completed_at = ?"
                        + " WHERE status IN ('QUEUED', 'RUNNING') AND started_at < ?",
                Timestamp.from(now), Timestamp.from(now.minus(timeout)));
    }

    public Optional<BatchRow> active() {
        return jdbc.query(COLS + " WHERE status IN ('QUEUED', 'RUNNING') ORDER BY id LIMIT 1", (rs, i) -> map(rs)).stream().findFirst();
    }

    public Optional<BatchRow> findById(long id) {
        return jdbc.query(COLS + " WHERE id = ?", (rs, i) -> map(rs), id).stream().findFirst();
    }

    public Optional<BatchRow> findByIdForUpdate(long id) {
        return jdbc.query(COLS + " WHERE id = ? FOR UPDATE", (rs, i) -> map(rs), id).stream().findFirst();
    }

    public Optional<BatchRow> findByNo(String batchNo) {
        return jdbc.query(COLS + " WHERE batch_no = ?", (rs, i) -> map(rs), batchNo).stream().findFirst();
    }

    public Optional<BatchRow> findByPowerJobInstance(long instanceId) {
        return jdbc.query(COLS + " WHERE powerjob_instance_id = ?", (rs, i) -> map(rs), instanceId).stream().findFirst();
    }

    /** 当天（业务日期）的下一个批次号：YYYYMMDD-NN（超过 99 用三位）。须在触发锁内调用。 */
    public String nextBatchNo(LocalDate day) {
        String prefix = String.format("%04d%02d%02d-", day.getYear(), day.getMonthValue(), day.getDayOfMonth());
        List<String> existing = jdbc.queryForList("SELECT batch_no FROM calc_batch WHERE batch_no LIKE ?", String.class, prefix + "%");
        int max = 0;
        for (String no : existing) {
            try {
                max = Math.max(max, Integer.parseInt(no.substring(prefix.length())));
            } catch (NumberFormatException e) {
                // 忽略非标准批次号
            }
        }
        return prefix + String.format("%02d", max + 1);
    }

    public record NewBatch(String batchNo, String triggerType, Long triggeredById, String triggeredByName, Long powerJobInstanceId,
                           String status, Instant startedAt, LocalDate calcDate, Integer paramVersionNo, Integer missingParamCount,
                           Integer participatingCount, String skippedBecauseBatchNo) {
    }

    public long insert(NewBatch b) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("INSERT INTO calc_batch (batch_no, trigger_type, triggered_by_id, triggered_by_name,"
                    + " powerjob_instance_id, status, started_at, calc_date, param_version_no, missing_param_count, participating_count,"
                    + " skipped_because_batch_no) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, b.batchNo());
            ps.setString(2, b.triggerType());
            ps.setObject(3, b.triggeredById());
            ps.setString(4, b.triggeredByName());
            ps.setObject(5, b.powerJobInstanceId());
            ps.setString(6, b.status());
            ps.setTimestamp(7, Timestamp.from(b.startedAt()));
            ps.setDate(8, b.calcDate() == null ? null : Date.valueOf(b.calcDate()));
            ps.setObject(9, b.paramVersionNo());
            ps.setObject(10, b.missingParamCount());
            ps.setObject(11, b.participatingCount());
            ps.setString(12, b.skippedBecauseBatchNo());
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    public int markRunning(long id) {
        return jdbc.update("UPDATE calc_batch SET status = 'RUNNING' WHERE id = ? AND status = 'QUEUED'", id);
    }

    public int markFailed(long id, String failureCode, Instant now) {
        return jdbc.update("UPDATE calc_batch SET status = 'FAILED', failure_code = ?, completed_at = ? WHERE id = ? AND status IN ('QUEUED', 'RUNNING')",
                failureCode, Timestamp.from(now), id);
    }

    public void markSucceeded(long id, int suggestionCount, Instant now) {
        jdbc.update("UPDATE calc_batch SET status = 'SUCCEEDED', suggestion_count = ?, completed_at = ? WHERE id = ?",
                suggestionCount, Timestamp.from(now), id);
    }

    public long count() {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM calc_batch", Long.class);
        return n == null ? 0 : n;
    }

    public List<BatchRow> page(int limit, long offset) {
        return jdbc.query(COLS + " ORDER BY started_at DESC, id DESC LIMIT ? OFFSET ?", (rs, i) -> map(rs), limit, offset);
    }

    public List<BatchRow> successful() {
        return jdbc.query(COLS + " WHERE status = 'SUCCEEDED' ORDER BY started_at DESC, id DESC", (rs, i) -> map(rs));
    }

    public Optional<BatchRow> latestSuccessful() {
        return jdbc.query(COLS + " WHERE status = 'SUCCEEDED' ORDER BY started_at DESC, id DESC LIMIT 1", (rs, i) -> map(rs)).stream().findFirst();
    }

    public void setStartedAt(long id, Instant startedAt) {
        jdbc.update("UPDATE calc_batch SET started_at = ? WHERE id = ?", Timestamp.from(startedAt), id);
    }

    public static String display(Times times, Instant i) {
        return times.iso(i);
    }
}

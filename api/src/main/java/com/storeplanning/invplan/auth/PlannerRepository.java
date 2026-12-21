package com.storeplanning.invplan.auth;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PlannerRepository {
    private final JdbcTemplate jdbc;

    public PlannerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record PlannerRow(long id, String loginName, String displayName, String passwordHash) {
    }

    public Optional<PlannerRow> findByLogin(String loginName) {
        return jdbc.query("SELECT id, login_name, display_name, password_hash FROM planner WHERE login_name = ?",
                (rs, i) -> new PlannerRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)), loginName)
                .stream().findFirst();
    }

    /** 不存在则建，存在则更新显示名与口令；返回是否新建。 */
    public boolean upsert(String loginName, String displayName, String passwordHash, Instant now) {
        Timestamp ts = Timestamp.from(now);
        int updated = jdbc.update("UPDATE planner SET display_name = ?, password_hash = ?, updated_at = ? WHERE login_name = ?",
                displayName, passwordHash, ts, loginName);
        if (updated > 0) {
            return false;
        }
        jdbc.update("INSERT INTO planner (login_name, display_name, password_hash, created_at, updated_at) VALUES (?, ?, ?, ?, ?)",
                loginName, displayName, passwordHash, ts, ts);
        return true;
    }
}

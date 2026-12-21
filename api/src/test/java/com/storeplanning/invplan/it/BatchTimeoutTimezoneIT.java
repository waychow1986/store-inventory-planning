package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.storeplanning.invplan.batch.BatchRepository;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** 超时判定与数据库会话时区无关（计划 5.4、R-12）。 */
class BatchTimeoutTimezoneIT {

    abstract static class Base extends IntegrationTestBase {
        @Autowired
        BatchRepository repo;

        void check() {
            String sessionTz = jdbc.queryForObject("SELECT @@session.time_zone", String.class);
            assertThat(sessionTz).isIn("+08:00", "-05:00");
            jdbc.update("UPDATE calc_batch SET status='FAILED', failure_code='CALC_ERROR' WHERE status IN ('QUEUED','RUNNING')");
            Instant now = Instant.now();
            jdbc.update("INSERT INTO calc_batch (batch_no, trigger_type, status, started_at) VALUES ('TZ-1', 'MANUAL', 'QUEUED', ?)", Timestamp.from(now));
            try {
                repo.failTimedOut(now, Duration.ofMinutes(30));
                assertThat(jdbc.queryForObject("SELECT status FROM calc_batch WHERE batch_no='TZ-1'", String.class)).isEqualTo("QUEUED");
                jdbc.update("UPDATE calc_batch SET started_at = ? WHERE batch_no='TZ-1'", Timestamp.from(now.minus(Duration.ofMinutes(29))));
                repo.failTimedOut(now, Duration.ofMinutes(30));
                assertThat(jdbc.queryForObject("SELECT status FROM calc_batch WHERE batch_no='TZ-1'", String.class)).isEqualTo("QUEUED");
                jdbc.update("UPDATE calc_batch SET started_at = ? WHERE batch_no='TZ-1'", Timestamp.from(now.minus(Duration.ofMinutes(31))));
                repo.failTimedOut(now, Duration.ofMinutes(30));
                assertThat(jdbc.queryForObject("SELECT CONCAT(status, '/', failure_code) FROM calc_batch WHERE batch_no='TZ-1'", String.class))
                        .isEqualTo("FAILED/TIMEOUT");
                Timestamp stored = jdbc.queryForObject("SELECT started_at FROM calc_batch WHERE batch_no='TZ-1'", Timestamp.class);
                assertThat(Duration.between(stored.toInstant(), now.minus(Duration.ofMinutes(31))).abs()).isLessThan(Duration.ofSeconds(1));
            } finally {
                jdbc.update("DELETE FROM calc_batch WHERE batch_no='TZ-1'");
            }
        }
    }

    @Nested
    @TestPropertySource(properties = "spring.datasource.hikari.connection-init-sql=SET time_zone='+08:00'")
    class EastEight extends Base {
        @Test
        void timeoutIndependentOfSessionTimeZone() {
            check();
        }
    }

    @Nested
    @TestPropertySource(properties = "spring.datasource.hikari.connection-init-sql=SET time_zone='-05:00'")
    class WestFive extends Base {
        @Test
        void timeoutIndependentOfSessionTimeZone() {
            check();
        }
    }
}

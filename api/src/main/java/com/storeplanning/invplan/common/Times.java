package com.storeplanning.invplan.common;

import com.storeplanning.invplan.config.AppProperties;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;

/** 时间口径：库内存 UTC，接口输出业务时区带偏移的 ISO-8601。 */
@Component
public class Times {
    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final ZoneId zone;

    public Times(AppProperties props) {
        this.zone = props.zone();
    }

    public ZoneId zone() {
        return zone;
    }

    public String iso(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, zone).format(ISO);
    }

    public String iso(Timestamp ts) {
        return ts == null ? null : iso(ts.toInstant());
    }

    public String display(Instant instant) {
        return instant == null ? "" : OffsetDateTime.ofInstant(instant, zone).format(DISPLAY);
    }

    public static Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }
}

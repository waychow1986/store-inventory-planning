package com.storeplanning.invplan.export;

import com.fasterxml.jackson.databind.JsonNode;
import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.batch.BatchRepository;
import com.storeplanning.invplan.batch.BatchRow;
import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.FieldError;
import com.storeplanning.invplan.common.Times;
import com.storeplanning.invplan.config.AppProperties;
import com.storeplanning.invplan.param.ParamRepository;
import com.storeplanning.invplan.storage.ObjectStorage;
import com.storeplanning.invplan.suggestion.SuggestionDto;
import com.storeplanning.invplan.suggestion.SuggestionFilter;
import com.storeplanning.invplan.suggestion.SuggestionRepository;
import com.storeplanning.invplan.suggestion.SuggestionStatus;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ExportService {
    private static final Logger log = LoggerFactory.getLogger(ExportService.class);
    private final SuggestionRepository suggestions;
    private final BatchRepository batches;
    private final ParamRepository params;
    private final ObjectStorage storage;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Times times;
    private final Duration ttl;

    public ExportService(SuggestionRepository suggestions, BatchRepository batches, ParamRepository params, ObjectStorage storage,
                         JdbcTemplate jdbc, Clock clock, Times times, AppProperties props) {
        this.suggestions = suggestions;
        this.batches = batches;
        this.params = params;
        this.storage = storage;
        this.jdbc = jdbc;
        this.clock = clock;
        this.times = times;
        this.ttl = Duration.ofMinutes(props.exportTtlMinutes());
    }

    public record Created(String exportId, String fileName, int rowCount, String batchNo, int paramVersionNo, String filtersText,
                          String createdAt, String expiresAt, String downloadPath) {
    }

    public record Info(String exportId, String fileName, int rowCount, String createdAt, String expiresAt, boolean expired) {
    }

    private static ApiException invalid(String field, String message) {
        return ApiException.validation(message, List.of(new FieldError(field, "INVALID", message)));
    }

    private static String text(JsonNode body, String field, int max) {
        JsonNode n = body == null ? null : body.get(field);
        if (n == null || n.isNull()) {
            return null;
        }
        if (!n.isTextual()) {
            throw invalid(field, "参数 " + field + " 格式不正确");
        }
        String v = n.asText().trim();
        if (v.isEmpty()) {
            return null;
        }
        if (v.length() > max) {
            throw invalid(field, "参数 " + field + " 过长");
        }
        return v;
    }

    /** 可选布尔字段：缺省或 null 为 false；不是 JSON 布尔时 400（计划 3.7、D-10）。 */
    private static boolean bool(JsonNode body, String field) {
        JsonNode n = body == null ? null : body.get(field);
        if (n == null || n.isNull()) {
            return false;
        }
        if (!n.isBoolean()) {
            throw invalid(field, "参数 " + field + " 格式不正确");
        }
        return n.booleanValue();
    }

    public Created create(JsonNode body, CurrentPlanner planner) {
        String batchNo = text(body, "batchNo", 16);
        if (batchNo == null) {
            throw invalid("batchNo", "请选择批次");
        }
        BatchRow b = batches.findByNo(batchNo).orElseThrow(() -> invalid("batchNo", "批次不存在"));
        if (!"SUCCEEDED".equals(b.status())) {
            throw invalid("batchNo", "该批次没有补货建议");
        }
        String store = text(body, "storeCode", 16);
        String storeName = null;
        if (store != null) {
            storeName = jdbc.query("SELECT name FROM store WHERE code = ?", rs -> rs.next() ? rs.getString(1) : null, store);
            if (storeName == null || !params.storeExists(store)) {
                throw invalid("storeCode", "门店不存在");
            }
        }
        String keyword = text(body, "keyword", 64);
        String status = text(body, "status", 16);
        if (status != null && !SuggestionStatus.ALL.contains(status)) {
            throw invalid("status", "状态不正确");
        }
        boolean reviewNeeded = bool(body, "reviewNeeded");
        if (reviewNeeded && !batches.latestSuccessful().map(l -> l.id() == b.id()).orElse(false)) {
            throw invalid("reviewNeeded", "较早的批次没有复核标记");
        }
        SuggestionFilter f = new SuggestionFilter(b.id(), store, keyword, status, reviewNeeded ? b.paramVersionNo() : null);
        List<SuggestionDto> rows = suggestions.all(f);
        if (rows.isEmpty()) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "EMPTY_RESULT", "当前条件下没有可导出的建议");
        }
        Instant now = clock.instant();
        Instant expires = now.plus(ttl);
        String filters = f.describe(storeName);
        String fileName = "补货建议_" + b.batchNo() + (store == null ? "" : "_" + store) + ".xlsx";
        byte[] xlsx = ExportWorkbook.build(new ExportWorkbook.Meta(b.batchNo(), b.paramVersionNo(), filters, planner.displayName(),
                times.display(now)), rows);
        String id = UUID.randomUUID().toString();
        String key = "exports/" + id + ".xlsx";
        storage.put(key, xlsx, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        jdbc.update("INSERT INTO export_file (id, batch_id, store_code, keyword, status_filter, filters_text, row_count, file_name, object_key,"
                        + " created_by_id, created_by_name, created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, b.id(), store, keyword, status, filters, rows.size(), fileName, key, planner.id(), planner.displayName(),
                Timestamp.from(now), Timestamp.from(expires));
        log.info("已生成导出文件，{} 条", rows.size());
        return new Created(id, fileName, rows.size(), b.batchNo(), b.paramVersionNo(), filters, times.iso(now), times.iso(expires),
                "/exports/" + id);
    }

    private Map<String, Object> record(String exportId) {
        if (exportId == null || !exportId.matches("[0-9a-f-]{36}")) {
            throw ApiException.notFound("EXPORT_NOT_FOUND", "下载链接不存在");
        }
        Optional<Map<String, Object>> r = jdbc.queryForList(
                "SELECT id, file_name, row_count, created_at, expires_at, object_key FROM export_file WHERE id = ?", exportId).stream().findFirst();
        return r.orElseThrow(() -> ApiException.notFound("EXPORT_NOT_FOUND", "下载链接不存在"));
    }

    public Info info(String exportId) {
        Map<String, Object> r = record(exportId);
        Instant expires = jdbc.queryForObject("SELECT expires_at FROM export_file WHERE id = ?", Timestamp.class, exportId).toInstant();
        Instant created = jdbc.queryForObject("SELECT created_at FROM export_file WHERE id = ?", Timestamp.class, exportId).toInstant();
        return new Info(exportId, (String) r.get("file_name"), ((Number) r.get("row_count")).intValue(), times.iso(created),
                times.iso(expires), !clock.instant().isBefore(expires));
    }

    public record FileContent(String fileName, byte[] bytes) {
    }

    public FileContent file(String exportId) {
        Map<String, Object> r = record(exportId);
        Info i = info(exportId);
        if (i.expired()) {
            throw new ApiException(org.springframework.http.HttpStatus.GONE, "EXPORT_EXPIRED", "下载链接已失效").with("expiresAt", i.expiresAt());
        }
        return new FileContent((String) r.get("file_name"), storage.get((String) r.get("object_key")));
    }

}

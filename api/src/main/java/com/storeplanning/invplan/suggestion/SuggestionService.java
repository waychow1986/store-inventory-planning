package com.storeplanning.invplan.suggestion;

import com.fasterxml.jackson.databind.JsonNode;
import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.batch.BatchRepository;
import com.storeplanning.invplan.batch.BatchRow;
import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.FieldError;
import com.storeplanning.invplan.common.QueryParams;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 调整与确认：只有最近一个成功批次可以；已确认的不能再调整；先到者生效（计划 3.7）。 */
@Service
public class SuggestionService {
    private final SuggestionRepository repo;
    private final BatchRepository batches;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public SuggestionService(SuggestionRepository repo, BatchRepository batches, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock) {
        this.repo = repo;
        this.batches = batches;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    /** 查询参数中的批次：必须存在且是成功批次。 */
    public BatchRow successfulBatch(QueryParams q, boolean required) {
        String no = required ? q.requireString("batchNo", 16) : q.optString("batchNo", 16);
        if (no == null) {
            return batches.latestSuccessful().orElse(null);
        }
        BatchRow b = batches.findByNo(no).orElseThrow(() -> ApiException.badQuery("batchNo", "批次不存在"));
        if (!"SUCCEEDED".equals(b.status())) {
            throw ApiException.badQuery("batchNo", "该批次没有补货建议");
        }
        return b;
    }

    public boolean isLatest(long batchId) {
        return batches.latestSuccessful().map(b -> b.id() == batchId).orElse(false);
    }


    private ApiException confirmedError() {
        return ApiException.conflict("SUGGESTION_CONFIRMED", "这条建议已确认，不能再调整");
    }

    private ApiException notLatest() {
        return ApiException.conflict("BATCH_NOT_LATEST", "这是较早的批次，只能查看和导出，不能确认或调整");
    }

    static Integer parseQuantity(JsonNode body) {
        JsonNode n = body == null ? null : body.get("quantity");
        if (n == null || n.isNull() || (n.isTextual() && n.asText().trim().isEmpty())) {
            throw qtyError("REQUIRED", "请输入调整后数量");
        }
        if (!n.isNumber()) {
            throw qtyError("NOT_INTEGER", "调整后数量必须是整数");
        }
        BigDecimal v;
        try {
            v = n.decimalValue();
        } catch (NumberFormatException | ArithmeticException e) {
            throw qtyError("NOT_INTEGER", "调整后数量必须是整数");
        }
        if (v.stripTrailingZeros().scale() > 0) {
            throw qtyError("NOT_INTEGER", "调整后数量必须是整数");
        }
        if (v.signum() < 0) {
            throw qtyError("NEGATIVE", "调整后数量不能为负数");
        }
        if (v.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) {
            throw qtyError("NOT_INTEGER", "调整后数量超出允许的范围");
        }
        return v.intValueExact();
    }

    static ApiException qtyError(String code, String message) {
        return ApiException.validation(message, List.of(new FieldError("quantity", code, message)));
    }

    public record AdjustResult(boolean changed, SuggestionDto suggestion) {
    }

    public AdjustResult adjust(long id, JsonNode body, CurrentPlanner planner) {
        if (repo.find(id).isEmpty()) {
            throw ApiException.notFound("SUGGESTION_NOT_FOUND", "补货建议不存在");
        }
        int qty = parseQuantity(body);
        boolean changed = Boolean.TRUE.equals(tx.execute(s -> {
            SuggestionRepository.Locked l = repo.lock(id).orElseThrow(() -> ApiException.notFound("SUGGESTION_NOT_FOUND", "补货建议不存在"));
            if (!isLatest(l.batchId())) {
                throw notLatest();
            }
            if ("CONFIRMED".equals(l.status())) {
                throw confirmedError();
            }
            if (qty > 0 && qty < l.moq()) {
                throw qtyError("BELOW_MOQ", "调整后数量需为 0 或不小于最小起订量 " + l.moq());
            }
            if (qty == l.currentQty()) {
                return false;
            }
            Instant now = clock.instant();
            jdbc.update("UPDATE suggestion SET adjusted_qty = ?, status = 'ADJUSTED' WHERE id = ? AND status <> 'CONFIRMED'", qty, id);
            jdbc.update("INSERT INTO suggestion_adjustment (suggestion_id, before_qty, after_qty, adjusted_by_id, adjusted_by_name, adjusted_at)"
                    + " VALUES (?, ?, ?, ?, ?, ?)", id, l.currentQty(), qty, planner.id(), planner.displayName(), Timestamp.from(now));
            return true;
        }));
        return new AdjustResult(changed, repo.find(id).orElseThrow());
    }

    public SuggestionDto confirm(long id, CurrentPlanner planner) {
        if (repo.find(id).isEmpty()) {
            throw ApiException.notFound("SUGGESTION_NOT_FOUND", "补货建议不存在");
        }
        tx.executeWithoutResult(s -> {
            SuggestionRepository.Locked l = repo.lock(id).orElseThrow();
            if (!isLatest(l.batchId())) {
                throw notLatest();
            }
            if ("CONFIRMED".equals(l.status())) {
                throw ApiException.conflict("SUGGESTION_CONFIRMED", "这条建议已确认");
            }
            jdbc.update("UPDATE suggestion SET status = 'CONFIRMED', confirmed_qty = COALESCE(adjusted_qty, suggested_qty), confirmed_by_id = ?,"
                    + " confirmed_by_name = ?, confirmed_at = ? WHERE id = ? AND status <> 'CONFIRMED'",
                    planner.id(), planner.displayName(), Timestamp.from(clock.instant()), id);
        });
        return repo.find(id).orElseThrow();
    }

    public record BulkResult(int confirmedCount, int alreadyConfirmedCount) {
    }

    public BulkResult confirmMany(JsonNode body, CurrentPlanner planner) {
        JsonNode ids = body == null ? null : body.get("ids");
        if (ids == null || !ids.isArray() || ids.isEmpty()) {
            throw ApiException.validation("请至少选择一条建议", List.of(new FieldError("ids", "REQUIRED", "请至少选择一条建议")));
        }
        if (ids.size() > 200) {
            throw ApiException.validation("一次最多确认 200 条建议", List.of(new FieldError("ids", "OUT_OF_RANGE", "一次最多确认 200 条建议")));
        }
        Set<Long> unique = new LinkedHashSet<>();
        for (JsonNode n : ids) {
            if (!n.canConvertToLong() || !n.isIntegralNumber()) {
                throw ApiException.validation("建议编号不正确", List.of(new FieldError("ids", "INVALID", "建议编号不正确")));
            }
            unique.add(n.asLong());
        }
        return tx.execute(s -> {
            List<Long> idList = new ArrayList<>(unique);
            String in = String.join(",", idList.stream().map(x -> "?").toList());
            List<SuggestionRepository.Locked> rows = jdbc.query(
                    "SELECT id, batch_id, status, suggested_qty, adjusted_qty, moq FROM suggestion WHERE id IN (" + in + ") FOR UPDATE",
                    (rs, i) -> new SuggestionRepository.Locked(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getInt(4),
                            (Integer) rs.getObject(5), rs.getInt(6)), idList.toArray());
            if (rows.size() != idList.size()) {
                throw ApiException.validation("选择的建议中有不存在的记录", List.of(new FieldError("ids", "NOT_FOUND", "选择的建议中有不存在的记录")));
            }
            long batchId = rows.get(0).batchId();
            if (rows.stream().anyMatch(r -> r.batchId() != batchId)) {
                throw ApiException.validation("只能确认同一批次的建议", List.of(new FieldError("ids", "CROSS_BATCH", "只能确认同一批次的建议")));
            }
            if (!isLatest(batchId)) {
                throw notLatest();
            }
            List<Object> args = new ArrayList<>(List.of(planner.id(), planner.displayName(), Timestamp.from(clock.instant())));
            args.addAll(idList);
            int updated = jdbc.update("UPDATE suggestion SET status = 'CONFIRMED', confirmed_qty = COALESCE(adjusted_qty, suggested_qty),"
                    + " confirmed_by_id = ?, confirmed_by_name = ?, confirmed_at = ? WHERE status <> 'CONFIRMED' AND id IN (" + in + ")",
                    args.toArray());
            return new BulkResult(updated, idList.size() - updated);
        });
    }

    public Optional<SuggestionDto> find(long id) {
        return repo.find(id);
    }

}

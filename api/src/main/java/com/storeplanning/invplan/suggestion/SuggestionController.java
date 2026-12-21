package com.storeplanning.invplan.suggestion;

import com.fasterxml.jackson.databind.JsonNode;
import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.batch.BatchRepository;
import com.storeplanning.invplan.batch.BatchRow;
import com.storeplanning.invplan.common.AllowedQuery;
import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.PageResult;
import com.storeplanning.invplan.common.QueryParams;
import com.storeplanning.invplan.common.Times;
import com.storeplanning.invplan.param.ParamRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SuggestionController {
    private final SuggestionService service;
    private final SuggestionRepository repo;
    private final ParamRepository params;
    private final Times times;
    private final BatchRepository batches;

    public SuggestionController(SuggestionService service, SuggestionRepository repo, ParamRepository params, Times times,
                                BatchRepository batches) {
        this.batches = batches;
        this.service = service;
        this.repo = repo;
        this.params = params;
        this.times = times;
    }

    public record OverviewBatch(String batchNo, String triggerType, String triggeredByName, String startedAt, String completedAt,
                                Integer paramVersionNo, Integer missingParamCount, int suggestionCount, int needReplenishCount,
                                int pendingCount, int adjustedCount, int confirmedCount, Integer reviewCount) {
    }

    public record Overview(OverviewBatch batch, boolean editable, String latestBatchNo) {
    }

    private static int n(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }

    @GetMapping("/api/suggestions/overview")
    @AllowedQuery({"batchNo"})
    public Overview overview(HttpServletRequest request) {
        BatchRow b = service.successfulBatch(QueryParams.of(request), false);
        if (b == null) {
            return new Overview(null, false, null);
        }
        String latest = batches.latestSuccessful().map(BatchRow::batchNo).orElse(null);
        Map<String, Object> c = repo.counts(b.id());
        boolean isLatest = b.batchNo().equals(latest);
        Integer reviewCount = isLatest && b.paramVersionNo() != null ? Integer.valueOf(repo.reviewCount(b.id(), b.paramVersionNo())) : null;
        OverviewBatch ob = new OverviewBatch(b.batchNo(), b.triggerType(), b.triggeredByName(), times.iso(b.startedAt()),
                times.iso(b.completedAt()), b.paramVersionNo(), b.missingParamCount(), n(c.get("total")), n(c.get("need")),
                n(c.get("pending")), n(c.get("adjusted")), n(c.get("confirmed")), reviewCount);
        return new Overview(ob, isLatest, latest);
    }

    private static final Set<String> BOOLEAN = Set.of("true", "false");

    @GetMapping("/api/suggestions")
    @AllowedQuery({"batchNo", "storeCode", "keyword", "status", "reviewNeeded", "page", "size"})
    public PageResult<SuggestionDto> list(HttpServletRequest request) {
        QueryParams q = QueryParams.of(request);
        BatchRow b = service.successfulBatch(q, true);
        String store = q.optString("storeCode", 16);
        if (store != null && !params.storeExists(store)) {
            throw ApiException.badQuery("storeCode", "门店不存在");
        }
        String keyword = q.optString("keyword", 64);
        String status = q.optEnum("status", SuggestionStatus.ALL);
        boolean reviewNeeded = "true".equals(q.optEnum("reviewNeeded", BOOLEAN));
        boolean latest = service.isLatest(b.id());
        if (reviewNeeded && !latest) {
            throw ApiException.badQuery("reviewNeeded", "较早的批次没有复核标记");
        }
        SuggestionFilter f = new SuggestionFilter(b.id(), store, keyword, status,
                reviewNeeded ? b.paramVersionNo() : null);
        PageResult<SuggestionDto> page = repo.page(f, q.paging());
        if (!latest || b.paramVersionNo() == null) {
            return page;
        }
        return new PageResult<>(repo.withReview(page.items(), b.paramVersionNo()), page.total(), page.page(), page.size());
    }

    @PutMapping("/api/suggestions/{id}/adjustment")
    public SuggestionService.AdjustResult adjust(@PathVariable long id, @RequestBody(required = false) JsonNode body, CurrentPlanner planner) {
        return service.adjust(id, body, planner);
    }

    public record ConfirmResult(SuggestionDto suggestion) {
    }

    @PostMapping("/api/suggestions/{id}/confirmation")
    public ConfirmResult confirm(@PathVariable long id, CurrentPlanner planner) {
        return new ConfirmResult(service.confirm(id, planner));
    }

    @PostMapping("/api/suggestions/confirmations")
    public SuggestionService.BulkResult confirmMany(@RequestBody(required = false) JsonNode body, CurrentPlanner planner) {
        return service.confirmMany(body, planner);
    }

    public record AdjustmentLog(List<SuggestionRepository.Adjustment> adjustments, String confirmedByName, String confirmedAt) {
    }

    @GetMapping("/api/suggestions/{id}/adjustments")
    public AdjustmentLog adjustments(@PathVariable long id) {
        SuggestionDto s = repo.find(id).orElseThrow(() -> ApiException.notFound("SUGGESTION_NOT_FOUND", "补货建议不存在"));
        return new AdjustmentLog(repo.adjustments(id), s.confirmedByName(), s.confirmedAt());
    }
}

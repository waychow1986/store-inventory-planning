package com.storeplanning.invplan.batch;

import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.common.AllowedQuery;
import com.storeplanning.invplan.common.QueryParams;
import com.storeplanning.invplan.common.Times;
import com.storeplanning.invplan.param.ParamVersionService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BatchController {
    private final BatchRepository repo;
    private final BatchService service;
    private final BatchMapper mapper;
    private final ParamVersionService versions;
    private final Times times;

    public BatchController(BatchRepository repo, BatchService service, BatchMapper mapper, ParamVersionService versions, Times times) {
        this.repo = repo;
        this.service = service;
        this.mapper = mapper;
        this.versions = versions;
        this.times = times;
    }

    public record BatchPage(List<BatchDto> items, long total, int page, int size, BatchDto active) {
    }

    public record TriggerPreview(int currentParamVersion, int participatingCount, int missingParamCount, BatchDto active) {
    }

    public record SuccessfulBatch(String batchNo, String triggerType, String triggeredByName, String startedAt, String completedAt,
                                  Integer paramVersionNo, boolean latest) {
    }

    @GetMapping("/api/batches")
    @AllowedQuery({"page", "size"})
    public BatchPage list(HttpServletRequest request) {
        QueryParams.Paging p = QueryParams.of(request).paging();
        List<BatchDto> items = repo.page(p.size(), p.offset()).stream().map(mapper::toDto).toList();
        return new BatchPage(items, repo.count(), p.page(), p.size(), repo.active().map(mapper::toDto).orElse(null));
    }

    @GetMapping("/api/batches/trigger-preview")
    public TriggerPreview preview() {
        int v = versions.currentVersion();
        ParamVersionService.Stats st = versions.countFor(v);
        return new TriggerPreview(v, st.configuredCount(), st.missingCount(), repo.active().map(mapper::toDto).orElse(null));
    }

    @PostMapping("/api/batches")
    public ResponseEntity<BatchDto> trigger(CurrentPlanner planner) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toDto(service.triggerManual(planner)));
    }

    @GetMapping("/api/batches/successful")
    public List<SuccessfulBatch> successful() {
        List<BatchRow> rows = repo.successful();
        return rows.stream().map(b -> new SuccessfulBatch(b.batchNo(), b.triggerType(), b.triggeredByName(), times.iso(b.startedAt()),
                times.iso(b.completedAt()), b.paramVersionNo(), b == rows.get(0))).toList();
    }
}

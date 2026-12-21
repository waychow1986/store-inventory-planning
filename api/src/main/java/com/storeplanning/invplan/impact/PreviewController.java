package com.storeplanning.invplan.impact;

import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.common.AllowedQuery;
import com.storeplanning.invplan.common.PageResult;
import com.storeplanning.invplan.common.QueryParams;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** 影响预览的确认、取消与明细（单条与导入共用，计划 3.4、3.5）。 */
@RestController
public class PreviewController {
    private final PreviewService service;

    public PreviewController(PreviewService service) {
        this.service = service;
    }

    @PostMapping("/api/param-previews/{previewId}/confirmation")
    public PreviewService.ConfirmResult confirm(@PathVariable String previewId, CurrentPlanner planner, HttpServletRequest request) {
        return service.confirm(previewId, planner, SessionKey.of(request));
    }

    @PostMapping("/api/param-previews/{previewId}/cancellation")
    public PreviewService.CancelResult cancel(@PathVariable String previewId, CurrentPlanner planner, HttpServletRequest request) {
        return service.cancel(previewId, planner, SessionKey.of(request));
    }

    @GetMapping("/api/param-previews/{previewId}/items")
    @AllowedQuery({"storeCode", "changedOnly", "page", "size"})
    public PageResult<ImpactItem> items(@PathVariable String previewId, CurrentPlanner planner, HttpServletRequest request) {
        return service.items(previewId, QueryParams.of(request), planner, SessionKey.of(request));
    }
}

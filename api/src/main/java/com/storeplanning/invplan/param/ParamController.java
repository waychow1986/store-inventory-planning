package com.storeplanning.invplan.param;

import com.fasterxml.jackson.databind.JsonNode;
import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.common.AllowedQuery;
import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.PageResult;
import com.storeplanning.invplan.common.QueryParams;
import com.storeplanning.invplan.impact.PreviewService;
import com.storeplanning.invplan.impact.SessionKey;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ParamController {
    private final ParamRepository repo;
    private final PreviewService previews;
    private final ParamVersionService versions;

    public ParamController(ParamRepository repo, PreviewService previews, ParamVersionService versions) {
        this.repo = repo;
        this.previews = previews;
        this.versions = versions;
    }

    public record Summary(ParamRepository.VersionInfo currentVersion, int totalCount, int configuredCount, int missingCount) {
    }

    @GetMapping("/api/params/summary")
    public Summary summary() {
        int v = versions.currentVersion();
        ParamVersionService.Stats st = versions.countFor(v);
        return new Summary(repo.versionInfo(v), st.totalCount(), st.configuredCount(), st.missingCount());
    }

    @GetMapping("/api/params")
    @AllowedQuery({"storeCode", "keyword", "paramStatus", "page", "size"})
    public PageResult<ParamItem> list(HttpServletRequest request) {
        QueryParams q = QueryParams.of(request);
        String store = q.optString("storeCode", 16);
        if (store != null && !repo.storeExists(store)) {
            throw ApiException.badQuery("storeCode", "门店不存在");
        }
        String keyword = q.optString("keyword", 64);
        String status = q.optEnum("paramStatus", Set.of("ALL", "CONFIGURED", "MISSING"));
        return repo.list(store, keyword, status, q.paging());
    }

    /** 单条影响预览（替换原直接保存，计划 3.2）：校验通过且有改动时生成预览，不保存。 */
    @PostMapping("/api/params/{storeCode}/{productCode}/impact-preview")
    public PreviewService.SingleResult preview(@PathVariable String storeCode, @PathVariable String productCode,
                                               @RequestBody(required = false) JsonNode body, CurrentPlanner planner,
                                               HttpServletRequest request) {
        return previews.previewSingle(storeCode, productCode, body, planner, SessionKey.of(request));
    }

    @GetMapping("/api/params/{storeCode}/{productCode}/history")
    public List<ParamRepository.HistoryEntry> history(@PathVariable String storeCode, @PathVariable String productCode) {
        if (repo.find(storeCode, productCode).isEmpty()) {
            throw ApiException.notFound("STORE_PRODUCT_NOT_FOUND", "门店商品不存在");
        }
        return repo.history(storeCode, productCode);
    }
}

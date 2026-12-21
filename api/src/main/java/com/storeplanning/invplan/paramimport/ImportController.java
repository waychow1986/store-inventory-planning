package com.storeplanning.invplan.paramimport;

import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.common.AllowedQuery;
import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.QueryParams;
import com.storeplanning.invplan.impact.SessionKey;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class ImportController {
    public static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private final ImportService service;
    private final ImportRepository repo;

    public ImportController(ImportService service, ImportRepository repo) {
        this.service = service;
        this.repo = repo;
    }

    @PostMapping("/api/param-imports")
    public ImportResult upload(@RequestParam("file") MultipartFile file, CurrentPlanner planner, HttpServletRequest request)
            throws IOException {
        return service.importFile(file.getOriginalFilename(), file.getSize(), file.getBytes(), planner, SessionKey.of(request));
    }

    /** 重新查看影响 / 估算失败后重试（计划 3.3）：用同一份已上传文件按最新参数重新校验与估算。 */
    @PostMapping("/api/param-imports/{importId}/impact-preview")
    public ImportResult rePreview(@PathVariable long importId, CurrentPlanner planner, HttpServletRequest request) {
        return service.rePreview(importId, planner, SessionKey.of(request));
    }

    /** 取消导入（计划 3.3）。 */
    @PostMapping("/api/param-imports/{importId}/cancellation")
    public ImportRepository.ImportRecord cancel(@PathVariable long importId, CurrentPlanner planner) {
        return service.cancel(importId, planner);
    }

    @GetMapping("/api/param-imports")
    @AllowedQuery({"limit"})
    public List<ImportRepository.ImportRecord> recent(HttpServletRequest request) {
        int limit = QueryParams.of(request).optInt("limit", 1, 50, 10, " 1～50 的整数");
        return repo.recent(limit);
    }

    @GetMapping("/api/param-imports/{id}/errors.xlsx")
    public ResponseEntity<byte[]> errors(@PathVariable long id) {
        Map<String, Object> rec = repo.find(id).orElseThrow(() -> ApiException.notFound("IMPORT_NOT_FOUND", "导入记录不存在"));
        List<ImportError> errors = repo.errors(id);
        if (errors.isEmpty()) {
            throw ApiException.conflict("NO_ERRORS", "这次导入没有行级错误");
        }
        String name = String.valueOf(rec.get("file_name"));
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        return file(base + "_错误清单.xlsx", XLSX, ImportFiles.errorsXlsx(errors));
    }

    @GetMapping("/api/param-imports/templates/{format}")
    public ResponseEntity<byte[]> template(@PathVariable String format) {
        return switch (format) {
            case "xlsx" -> file("参数导入模板.xlsx", XLSX, ImportFiles.templateXlsx());
            case "csv" -> file("参数导入模板.csv", MediaType.parseMediaType("text/csv; charset=UTF-8"), ImportFiles.templateCsv());
            default -> throw ApiException.notFound("TEMPLATE_NOT_FOUND", "模板不存在");
        };
    }

    public static ResponseEntity<byte[]> file(String name, MediaType type, byte[] body) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(type);
        h.setContentDisposition(ContentDisposition.attachment().filename(name, java.nio.charset.StandardCharsets.UTF_8).build());
        h.setCacheControl("no-store");
        return ResponseEntity.ok().headers(h).body(body);
    }
}

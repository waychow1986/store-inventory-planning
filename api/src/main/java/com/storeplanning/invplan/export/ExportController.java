package com.storeplanning.invplan.export;

import com.fasterxml.jackson.databind.JsonNode;
import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.paramimport.ImportController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ExportController {
    private final ExportService service;

    public ExportController(ExportService service) {
        this.service = service;
    }

    @PostMapping("/api/exports")
    public ResponseEntity<ExportService.Created> create(@RequestBody(required = false) JsonNode body, CurrentPlanner planner) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(body, planner));
    }

    @GetMapping("/api/exports/{exportId}")
    public ExportService.Info info(@PathVariable String exportId) {
        return service.info(exportId);
    }

    @GetMapping("/api/exports/{exportId}/file")
    public ResponseEntity<byte[]> file(@PathVariable String exportId) {
        ExportService.FileContent f = service.file(exportId);
        return ImportController.file(f.fileName(), ImportController.XLSX, f.bytes());
    }
}

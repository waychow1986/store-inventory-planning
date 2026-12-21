package com.storeplanning.invplan.contract;

import java.io.IOException;
import java.io.InputStream;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 接口契约的机读版本（计划第 3 节）：需登录，经 /api 前缀与其他接口同样的会话校验。 */
@RestController
public class OpenApiController {
    private static final MediaType YAML = MediaType.parseMediaType("application/yaml;charset=UTF-8");

    @GetMapping("/api/openapi.yaml")
    public ResponseEntity<byte[]> openApi() throws IOException {
        try (InputStream in = new ClassPathResource("static/openapi.yaml").getInputStream()) {
            return ResponseEntity.ok().contentType(YAML).body(in.readAllBytes());
        }
    }
}

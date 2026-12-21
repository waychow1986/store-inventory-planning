package com.storeplanning.invplan.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.yaml.snakeyaml.Yaml;

/** 评审意见：接口契约的机读版本（计划第 3 节）与实际的接口一一对应。 */
class OpenApiContractTest {

    @SuppressWarnings("unchecked")
    private Map<String, Object> spec() throws Exception {
        try (InputStream in = new ClassPathResource("static/openapi.yaml").getInputStream()) {
            return new Yaml().load(in);
        }
    }

    private Set<String> implemented() throws Exception {
        ClassPathScanningCandidateComponentProvider scan = new ClassPathScanningCandidateComponentProvider(false);
        scan.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<String> out = new TreeSet<>();
        for (BeanDefinition bd : scan.findCandidateComponents("com.storeplanning.invplan")) {
            for (Method m : Class.forName(bd.getBeanClassName()).getDeclaredMethods()) {
                RequestMapping rm = AnnotatedElementUtils.findMergedAnnotation(m, RequestMapping.class);
                if (rm == null) {
                    continue;
                }
                for (String path : rm.path()) {
                    for (var method : rm.method()) {
                        out.add(method.name() + " " + path);
                    }
                }
            }
        }
        return out;
    }

    @Test
    @SuppressWarnings("unchecked")
    void everyImplementedEndpointIsInTheContractAndViceVersa() throws Exception {
        Map<String, Object> spec = spec();
        assertThat(spec.get("openapi").toString()).startsWith("3.");
        Set<String> documented = new TreeSet<>();
        Set<String> verbs = Set.of("get", "put", "post", "delete", "patch");
        ((Map<String, Object>) spec.get("paths")).forEach((path, item) -> ((Map<String, Object>) item).keySet().stream()
                .filter(verbs::contains).forEach(v -> documented.add(v.toUpperCase() + " " + path)));
        assertThat(documented).isEqualTo(implemented());
        assertThat(documented).contains("GET /api/openapi.yaml");
    }

    @Test
    @SuppressWarnings("unchecked")
    void fieldErrorCodesAndBatchStatusesMatchThePlan() throws Exception {
        Map<String, Object> schemas = (Map<String, Object>) ((Map<String, Object>) spec().get("components")).get("schemas");
        Map<String, Object> batch = (Map<String, Object>) ((Map<String, Object>) schemas.get("Batch")).get("properties");
        assertThat((Iterable<Object>) ((Map<String, Object>) batch.get("status")).get("enum"))
                .containsExactly("QUEUED", "RUNNING", "SUCCEEDED", "FAILED", "SKIPPED");
        assertThat(batch).containsKeys("batchNo", "triggerType", "triggeredByName", "startedAt", "completedAt", "paramVersionNo",
                "missingParamCount", "suggestionCount", "failureReason", "skippedNote");
        Map<String, Object> fe = (Map<String, Object>) ((Map<String, Object>) schemas.get("FieldError")).get("properties");
        assertThat((Iterable<Object>) ((Map<String, Object>) fe.get("code")).get("enum"))
                .containsExactly("REQUIRED", "NOT_INTEGER", "OUT_OF_RANGE", "NEGATIVE", "BELOW_MOQ");
    }
}

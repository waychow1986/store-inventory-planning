package com.storeplanning.invplan.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** AC-110：运行期间的日志不含登录口令与已注入的各项机密（只比较，不打印）。 */
@ExtendWith(OutputCaptureExtension.class)
class LogSecretsIT extends IntegrationTestBase {

    @Test
    void logsNeverContainPasswordsOrInjectedSecrets(CapturedOutput output) throws Exception {
        HttpTestClient c = planner("it-log-a", "日志计划员");
        c.login("it-log-a", "Wrong-Password-For-Log-Check");
        c.put("/api/params/S001/P002", Map.of("safetyDays", 61, "cycleDays", 1, "moq", 1));
        admin().write("PUT", "/api/admin/planners/it-log-b", Map.of("displayName", "x", "password", "Another-Secret-Pass-1"),
                Map.of("Authorization", "Bearer not-the-token-value"));
        BatchSupport.awaitNoActive(jdbc);
        String no = BatchSupport.trigger(c);
        BatchSupport.awaitStatus(jdbc, no, "SUCCEEDED", 30_000);

        List<String> secrets = new ArrayList<>(List.of(PASSWORD, "Wrong-Password-For-Log-Check", "Another-Secret-Pass-1"));
        System.getenv().forEach((k, v) -> {
            if (k.startsWith("AIDH_") && !k.endsWith("ACCESS_KEY") && k.matches(".*(PASSWORD|SECRET|TOKEN|KEY).*") && v != null && v.length() >= 6) {
                secrets.add(v);
            }
        });
        String all = output.getAll();
        int leaks = 0;
        for (String s : secrets) {
            if (all.contains(s)) {
                leaks++;
            }
        }
        assertThat(leaks).as("日志中出现的口令或机密个数").isZero();
    }
}

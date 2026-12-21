package com.storeplanning.invplan.config;

import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "invplan")
public record AppProperties(
        String timezone,
        String adminToken,
        String testSupportToken,
        int calcTimeoutMinutes,
        int sessionIdleMinutes,
        int exportTtlMinutes,
        Minio minio,
        PowerJob powerjob) {

    public ZoneId zone() {
        return ZoneId.of(timezone == null || timezone.isBlank() ? "Asia/Shanghai" : timezone);
    }

    public boolean testSupportEnabled() {
        return testSupportToken != null && !testSupportToken.isBlank();
    }

    public record Minio(String address, String bucket, String accessKey, String secretKey) {
    }

    public record PowerJob(boolean enabled, String address, String adminUsername, String adminPassword,
                           String appName, String appPassword, String jobName, String cron, int workerPort) {
    }
}

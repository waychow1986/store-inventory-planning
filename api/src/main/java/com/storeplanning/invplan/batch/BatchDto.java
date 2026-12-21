package com.storeplanning.invplan.batch;

public record BatchDto(String batchNo, String triggerType, String triggeredByName, String status, String startedAt, String completedAt,
                       Integer paramVersionNo, Integer missingParamCount, Integer suggestionCount, String failureReason,
                       String skippedNote) {
}

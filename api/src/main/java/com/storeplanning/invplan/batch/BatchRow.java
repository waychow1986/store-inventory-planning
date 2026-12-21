package com.storeplanning.invplan.batch;

import java.time.Instant;
import java.time.LocalDate;

public record BatchRow(long id, String batchNo, String triggerType, Long triggeredById, String triggeredByName, String status,
                       Instant startedAt, Instant completedAt, LocalDate calcDate, Integer paramVersionNo, Integer missingParamCount,
                       Integer participatingCount, Integer suggestionCount, String failureCode, String skippedBecauseBatchNo) {
}

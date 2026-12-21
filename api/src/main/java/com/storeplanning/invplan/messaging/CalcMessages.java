package com.storeplanning.invplan.messaging;

import java.util.List;

public final class CalcMessages {
    private CalcMessages() {
    }

    public record Request(long batchId, String batchNo, int paramVersionNo, String calcDate) {
    }

    public record Item(String storeCode, String productCode, int currentStock, String forecastFrom, String forecastTo, int forecastSum,
                       String avgDailyDemand, int safetyDays, int cycleDays, int moq, int suggestedStock, int suggestedQty,
                       boolean moqApplied) {
    }

    public record Result(long batchId, String batchNo, int paramVersionNo, String outcome, String failureCode, List<Item> items) {
    }

    public static String requestId(String batchNo) {
        return "request-" + batchNo;
    }

    public static String resultId(String batchNo) {
        return "result-" + batchNo;
    }
}

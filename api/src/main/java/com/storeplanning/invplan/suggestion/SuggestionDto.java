package com.storeplanning.invplan.suggestion;

public record SuggestionDto(long id, String batchNo, String storeCode, String storeName, String productCode, String productName,
                            int currentStock, String forecastFrom, String forecastTo, int forecastSum, String avgDailyDemand,
                            int safetyDays, int cycleDays, int moq, int suggestedStock, int suggestedQty, boolean moqApplied,
                            Integer adjustedQty, String status, Integer confirmedQty, String confirmedByName, String confirmedAt) {
}

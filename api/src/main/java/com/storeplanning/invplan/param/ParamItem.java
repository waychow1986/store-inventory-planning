package com.storeplanning.invplan.param;

public record ParamItem(String storeCode, String storeName, String productCode, String productName, boolean missing,
                        Integer safetyDays, Integer cycleDays, Integer moq, Integer lastVersionNo,
                        String updatedByName, String updatedAt) {
}

package com.storeplanning.invplan.paramimport;

public record ImportError(int rowNo, String storeCode, String productCode, String column, String reason, String rawValue) {
}

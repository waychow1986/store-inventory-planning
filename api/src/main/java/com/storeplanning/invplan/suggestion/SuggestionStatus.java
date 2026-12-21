package com.storeplanning.invplan.suggestion;

import java.util.Set;

public final class SuggestionStatus {
    public static final String CONFIRMED = "CONFIRMED";
    public static final Set<String> ALL = Set.of("PENDING", "ADJUSTED", "CONFIRMED");

    private SuggestionStatus() {
    }

    public static String label(String status) {
        return switch (status) {
            case "PENDING" -> "待确认";
            case "ADJUSTED" -> "已调整";
            case "CONFIRMED" -> "已确认";
            default -> status;
        };
    }
}

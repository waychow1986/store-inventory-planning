package com.storeplanning.invplan.paramimport;

import java.util.List;
import java.util.Map;

public record ImportResult(long id, String fileName, String status, String rejectCode, String message, List<String> missingColumns,
                           Map<String, String> limit, Integer dataRowCount, Integer errorRowCount, Integer errorCount,
                           List<ImportError> errors, Integer createdCount, Integer updatedCount, Integer unchangedCount,
                           int versionBefore, int versionAfter, String importedAt, String importedByName) {
}

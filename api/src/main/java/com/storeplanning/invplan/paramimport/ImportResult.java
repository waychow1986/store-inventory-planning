package com.storeplanning.invplan.paramimport;

import com.storeplanning.invplan.impact.PreviewService;
import java.util.List;
import java.util.Map;

/**
 * 上传与重新查看影响的结果。status 为 PENDING_CONFIRM（校验通过且有改动，参数尚未生效）时：preview 有值，或估算失败时
 * estimateFailed=true（计划 3.3）。
 */
public record ImportResult(long id, String fileName, String status, String rejectCode, String message, List<String> missingColumns,
                           Map<String, String> limit, Integer dataRowCount, Integer errorRowCount, Integer errorCount,
                           List<ImportError> errors, Integer createdCount, Integer updatedCount, Integer unchangedCount,
                           int versionBefore, int versionAfter, String importedAt, String importedByName,
                           PreviewService.ImportPreview preview, boolean estimateFailed) {
}

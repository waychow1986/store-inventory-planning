package com.storeplanning.invplan.suggestion;

/** “参数已变，建议复核”的说明（R10）：本批所用参数版本、之后最近一次修改、现值是否与本批所用参数相同。 */
public record ReviewInfo(int batchParamVersion, LatestChange latestChange, boolean currentSameAsBatch) {

    public record LatestChange(int versionNo, String changedAt, String changedByName, String sourceType, String importFileName,
                               Integer importRowNo) {
    }
}

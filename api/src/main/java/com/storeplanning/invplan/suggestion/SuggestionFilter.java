package com.storeplanning.invplan.suggestion;

/**
 * 补货建议的筛选条件（列表与导出共用）。reviewAfterVersion 不为空时只取带“参数已变，建议复核”标记的建议：
 * 该批（须为最近成功批次）锁定版本为 reviewAfterVersion，状态为已确认，且该门店商品在此版本之后有过单条或导入修订（BR-7）。
 */
public record SuggestionFilter(long batchId, String storeCode, String keyword, String status, Integer reviewAfterVersion) {

    public static final String REVIEW_TEXT = "参数已变，建议复核";

    public SuggestionFilter(long batchId, String storeCode, String keyword, String status) {
        this(batchId, storeCode, keyword, status, null);
    }

    /** 导出文件与弹框中的筛选条件文字；没有条件时写“无（全部建议）”；复核筛选写在末尾（FR-029）。 */
    public String describe(String storeName) {
        StringBuilder sb = new StringBuilder();
        if (storeCode != null) {
            sb.append("门店 ").append(storeCode).append(storeName == null ? "" : " " + storeName);
        }
        if (keyword != null) {
            if (!sb.isEmpty()) {
                sb.append("，");
            }
            sb.append("商品 “").append(keyword).append("”");
        }
        if (status != null) {
            if (!sb.isEmpty()) {
                sb.append("，");
            }
            sb.append("状态 ").append(SuggestionStatus.label(status));
        }
        if (reviewAfterVersion != null) {
            if (!sb.isEmpty()) {
                sb.append("，");
            }
            sb.append(REVIEW_TEXT);
        }
        return sb.isEmpty() ? "无（全部建议）" : sb.toString();
    }
}

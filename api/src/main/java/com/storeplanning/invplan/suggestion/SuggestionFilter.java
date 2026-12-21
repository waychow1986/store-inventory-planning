package com.storeplanning.invplan.suggestion;

/** 补货建议的筛选条件（列表与导出共用）。 */
public record SuggestionFilter(long batchId, String storeCode, String keyword, String status) {

    /** 导出文件与弹框中的筛选条件文字；没有条件时写“无（全部建议）”。 */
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
        return sb.isEmpty() ? "无（全部建议）" : sb.toString();
    }
}

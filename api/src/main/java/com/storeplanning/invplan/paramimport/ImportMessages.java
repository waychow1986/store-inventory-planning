package com.storeplanning.invplan.paramimport;

import java.util.List;
import java.util.Map;

final class ImportMessages {
    private ImportMessages() {
    }

    static String message(String rejectCode, List<String> missing) {
        return switch (rejectCode) {
            case "UNSUPPORTED_TYPE" -> "文件类型不支持。只能上传 .xlsx 或 .csv 文件";
            case "EMPTY" -> "文件中没有数据行";
            case "MISSING_COLUMNS" -> "缺少必需的列：" + String.join("、", missing)
                    + "。必需的列为：门店编码、商品编码、安全库存天数、补货周期、最小起订量";
            case "TOO_LARGE" -> "文件超过上限：文件大小不能超过 10 MB";
            case "TOO_MANY_ROWS" -> "文件超过上限：数据行数不能超过 5,000 行";
            case "UNREADABLE" -> "文件无法读取，请确认是有效的 .xlsx 或 .csv 文件";
            case "ROW_ERRORS" -> "导入未生效";
            default -> "导入未生效";
        };
    }

    static Map<String, String> limit(String rejectCode) {
        return switch (rejectCode) {
            case "TOO_LARGE" -> Map.of("name", "文件大小", "max", "10 MB");
            case "TOO_MANY_ROWS" -> Map.of("name", "数据行数", "max", "5,000 行");
            default -> null;
        };
    }
}

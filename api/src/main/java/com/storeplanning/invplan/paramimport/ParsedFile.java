package com.storeplanning.invplan.paramimport;

import java.util.List;
import java.util.Map;

/** 解析结果：要么是整体拒绝（rejectCode），要么是数据行。 */
public record ParsedFile(String rejectCode, List<String> missingColumns, List<Row> rows, int dataRowCount) {

    /** 一行数据：rowNo 为文件中的实际行号（表头所在行计为它的实际行号，通常为第 1 行）；values 为 5 个必需列的原始文本。 */
    public record Row(int rowNo, Map<String, String> values) {
    }

    public static ParsedFile reject(String code) {
        return new ParsedFile(code, List.of(), List.of(), 0);
    }

    public boolean rejected() {
        return rejectCode != null;
    }
}

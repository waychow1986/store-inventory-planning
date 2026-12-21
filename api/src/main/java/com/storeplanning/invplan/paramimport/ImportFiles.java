package com.storeplanning.invplan.paramimport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;

/** 模板与错误清单文件。 */
public final class ImportFiles {
    private ImportFiles() {
    }

    public static byte[] templateCsv() {
        String s = "﻿" + String.join(",", ImportColumns.REQUIRED) + "\r\n";
        return s.getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] templateXlsx() {
        return xlsx("参数导入模板", List.of(ImportColumns.REQUIRED), List.of());
    }

    public static byte[] errorsXlsx(List<ImportError> errors) {
        List<List<Object>> rows = errors.stream().map(e -> List.<Object>of(e.rowNo(), e.column(), e.reason(),
                e.rawValue() == null ? "" : e.rawValue())).toList();
        return xlsx("错误清单", List.of(List.of("行号", "列", "原因", "原值")), rows);
    }

    private static byte[] xlsx(String sheet, List<List<String>> header, List<List<Object>> rows) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            Workbook wb = new Workbook(out, "invplan", "1.0");
            Worksheet ws = wb.newWorksheet(sheet);
            int r = 0;
            for (List<String> h : header) {
                for (int c = 0; c < h.size(); c++) {
                    ws.value(r, c, h.get(c));
                    ws.style(r, c).bold().set();
                }
                r++;
            }
            for (List<Object> row : rows) {
                for (int c = 0; c < row.size(); c++) {
                    Object v = row.get(c);
                    if (v instanceof Number n) {
                        ws.value(r, c, n);
                    } else {
                        ws.value(r, c, String.valueOf(v));
                    }
                }
                r++;
            }
            wb.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }
}

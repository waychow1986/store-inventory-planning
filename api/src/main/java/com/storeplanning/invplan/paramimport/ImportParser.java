package com.storeplanning.invplan.paramimport;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.dhatim.fastexcel.reader.Cell;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.ReadingOptions;
import org.dhatim.fastexcel.reader.Sheet;

/**
 * 导入文件解析（计划 3.5 第 3 条）：0 字节 → EMPTY；读不了 → UNREADABLE；没有任何非空行 → EMPTY；
 * 第一个非空行为表头，缺列 → MISSING_COLUMNS；只有表头 → EMPTY；数据行超过 5,000 → TOO_MANY_ROWS。
 */
public final class ImportParser {

    private record RawRow(int rowNo, List<String> cells) {
        boolean blank() {
            return cells.stream().allMatch(c -> c == null || c.strip().isEmpty());
        }
    }

    private ImportParser() {
    }

    public static ParsedFile parse(byte[] content, boolean xlsx) {
        if (content.length == 0) {
            return ParsedFile.reject("EMPTY");
        }
        List<RawRow> rows;
        try {
            rows = xlsx ? readXlsx(content) : readCsv(content);
        } catch (IOException | RuntimeException e) {
            return ParsedFile.reject("UNREADABLE");
        }
        int headerIdx = -1;
        for (int i = 0; i < rows.size(); i++) {
            if (!rows.get(i).blank()) {
                headerIdx = i;
                break;
            }
        }
        if (headerIdx < 0) {
            return ParsedFile.reject("EMPTY");
        }
        Map<String, Integer> colIndex = new HashMap<>();
        List<String> header = rows.get(headerIdx).cells();
        for (int c = 0; c < header.size(); c++) {
            String name = header.get(c) == null ? "" : header.get(c).strip();
            if (!name.isEmpty()) {
                colIndex.putIfAbsent(name, c);
            }
        }
        List<String> missing = ImportColumns.REQUIRED.stream().filter(n -> !colIndex.containsKey(n)).toList();
        if (!missing.isEmpty()) {
            return new ParsedFile("MISSING_COLUMNS", missing, List.of(), 0);
        }
        List<ParsedFile.Row> data = new ArrayList<>();
        for (int i = headerIdx + 1; i < rows.size(); i++) {
            RawRow r = rows.get(i);
            if (r.blank()) {
                continue;
            }
            Map<String, String> values = new LinkedHashMap<>();
            for (String col : ImportColumns.REQUIRED) {
                int idx = colIndex.get(col);
                values.put(col, idx < r.cells().size() && r.cells().get(idx) != null ? r.cells().get(idx) : "");
            }
            data.add(new ParsedFile.Row(r.rowNo(), values));
            if (data.size() > ImportColumns.MAX_ROWS) {
                return new ParsedFile("TOO_MANY_ROWS", List.of(), List.of(), data.size());
            }
        }
        if (data.isEmpty()) {
            return ParsedFile.reject("EMPTY");
        }
        return new ParsedFile(null, List.of(), data, data.size());
    }

    private static List<RawRow> readXlsx(byte[] content) throws IOException {
        List<RawRow> out = new ArrayList<>();
        try (ReadableWorkbook wb = new ReadableWorkbook(new ByteArrayInputStream(content), new ReadingOptions(true, false))) {
            Optional<Sheet> first = wb.getFirstSheet() == null ? Optional.empty() : Optional.of(wb.getFirstSheet());
            if (first.isEmpty()) {
                return out;
            }
            try (Stream<org.dhatim.fastexcel.reader.Row> rows = first.get().openStream()) {
                rows.forEach(row -> {
                    List<String> cells = new ArrayList<>();
                    for (int c = 0; c < row.getCellCount(); c++) {
                        cells.add(cellText(row.getCell(c)));
                    }
                    out.add(new RawRow(row.getRowNum(), cells));
                });
            }
        }
        return out;
    }

    static String cellText(Cell cell) {
        if (cell == null) {
            return "";
        }
        switch (cell.getType()) {
            case NUMBER: {
                BigDecimal n = cell.asNumber();
                if (n == null) {
                    return "";
                }
                if (isDateFormat(cell.getDataFormatId(), cell.getDataFormatString())) {
                    // 日期格式的单元格：按日期文本交给校验（判为“不是整数”），不按内部的日期序号当作数字
                    try {
                        LocalDateTime d = cell.asDate();
                        return d.toLocalTime().equals(LocalTime.MIDNIGHT) ? d.toLocalDate().toString() : d.toString().replace('T', ' ');
                    } catch (RuntimeException e) {
                        return "日期 " + n.toPlainString();
                    }
                }
                return n.toPlainString();
            }
            case BOOLEAN: {
                // 布尔单元格的内部值是 1/0，按页面上看到的 TRUE/FALSE 交给校验（判为“不是整数”）
                Boolean b = cell.asBoolean();
                return b == null ? "" : (b ? "TRUE" : "FALSE");
            }
            case EMPTY:
                return "";
            default: {
                String raw = cell.getRawValue();
                if (raw == null) {
                    raw = cell.getText();
                }
                return raw == null ? "" : raw;
            }
        }
    }

    /** Excel 内置的日期时间格式编号，或自定义格式中（去掉引号、转义与方括号部分后）含日期时间占位符。 */
    static boolean isDateFormat(Integer id, String format) {
        if (id != null && ((id >= 14 && id <= 22) || (id >= 45 && id <= 47) || (id >= 27 && id <= 36) || (id >= 50 && id <= 58))) {
            return true;
        }
        if (format == null || format.isBlank() || "General".equalsIgnoreCase(format.strip())) {
            return false;
        }
        String f = format.replaceAll("\"[^\"]*\"", "").replaceAll("\\\\.", "").replaceAll("\\[[^\\]]*\\]", "");
        return f.matches("(?is).*[ymdhs].*");
    }

    private static List<RawRow> readCsv(byte[] content) throws IOException {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException e) {
            throw new IOException("not utf-8", e);
        }
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        List<RawRow> out = new ArrayList<>();
        CSVFormat format = CSVFormat.RFC4180.builder().setIgnoreEmptyLines(false).setTrim(false).get();
        try (CSVParser parser = CSVParser.parse(new StringReader(text), format)) {
            long nextLine = 1;
            for (CSVRecord rec : parser) {
                List<String> cells = new ArrayList<>();
                rec.forEach(cells::add);
                out.add(new RawRow((int) nextLine, cells));
                nextLine = parser.getCurrentLineNumber() + 1;
            }
        }
        return out;
    }
}

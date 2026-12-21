package com.storeplanning.invplan.paramimport;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.junit.jupiter.api.Test;

class ImportParserTest {

    static byte[] csv(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    /** rows: 每行的单元格；Number 写为数字单元格，其余写为文本；null 留空。 */
    static byte[] xlsx(List<List<Object>> rows) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Workbook wb = new Workbook(out, "t", "1.0");
        Worksheet ws = wb.newWorksheet("Sheet1");
        for (int r = 0; r < rows.size(); r++) {
            for (int c = 0; c < rows.get(r).size(); c++) {
                Object v = rows.get(r).get(c);
                if (v instanceof Number n) {
                    ws.value(r, c, n);
                } else if (v != null) {
                    ws.value(r, c, v.toString());
                }
            }
        }
        wb.finish();
        return out.toByteArray();
    }

    @Test
    void zeroByteFilesAreEmpty() {
        assertThat(ImportParser.parse(new byte[0], false).rejectCode()).isEqualTo("EMPTY");
        assertThat(ImportParser.parse(new byte[0], true).rejectCode()).isEqualTo("EMPTY");
    }

    @Test
    void blankCsvContentIsEmpty() {
        assertThat(ImportParser.parse(csv("﻿\r\n,,,,\r\n   \r\n"), false).rejectCode()).isEqualTo("EMPTY");
    }

    @Test
    void emptySheetIsEmpty() throws Exception {
        assertThat(ImportParser.parse(xlsx(List.of()), true).rejectCode()).isEqualTo("EMPTY");
    }

    @Test
    void headerOnlyIsEmpty() {
        assertThat(ImportParser.parse(csv("门店编码,商品编码,安全库存天数,补货周期,最小起订量\n"), false).rejectCode()).isEqualTo("EMPTY");
    }

    @Test
    void corruptFilesAreUnreadable() {
        assertThat(ImportParser.parse(csv("this is not a zip"), true).rejectCode()).isEqualTo("UNREADABLE");
        byte[] gbk = "门店编码,商品编码".getBytes(java.nio.charset.Charset.forName("GBK"));
        assertThat(ImportParser.parse(gbk, false).rejectCode()).isEqualTo("UNREADABLE");
    }

    @Test
    void missingColumnsAreListed() {
        ParsedFile p = ImportParser.parse(csv("门店编码,商品编码,安全库存天数,补货天数\nS001,P001,1,2\n"), false);
        assertThat(p.rejectCode()).isEqualTo("MISSING_COLUMNS");
        assertThat(p.missingColumns()).containsExactly("补货周期", "最小起订量");
    }

    @Test
    void columnOrderExtraColumnsBomAndBlankLinesWithRealRowNumbers() {
        String text = "﻿备注, 最小起订量 ,补货周期,商品编码,门店编码,安全库存天数\n"
                + "x,12,7,P001,S001,5\n"
                + "\n"
                + ",,,,,\n"
                + "y, 0 ,3, P002 ,S001,10.0\n";
        ParsedFile p = ImportParser.parse(csv(text), false);
        assertThat(p.rejected()).isFalse();
        assertThat(p.dataRowCount()).isEqualTo(2);
        assertThat(p.rows().get(0).rowNo()).isEqualTo(2);
        assertThat(p.rows().get(1).rowNo()).isEqualTo(5);
        assertThat(p.rows().get(0).values().get("最小起订量")).isEqualTo("12");
        assertThat(p.rows().get(1).values().get("商品编码")).isEqualTo(" P002 ");
    }

    @Test
    void xlsxNumbersAndRowNumbers() throws Exception {
        byte[] f = xlsx(List.of(
                List.of("门店编码", "商品编码", "安全库存天数", "补货周期", "最小起订量"),
                List.of("S001", "P001", 10.0, 7, 12),
                List.of(),
                List.of("S001", "P002", 7.5, 7, 0)));
        ParsedFile p = ImportParser.parse(f, true);
        assertThat(p.rejected()).isFalse();
        assertThat(p.rows()).hasSize(2);
        assertThat(p.rows().get(1).rowNo()).isEqualTo(4);
        ImportValidator.Result v = ImportValidator.validate(p.rows(), Set.of("S001"), Set.of("P001", "P002"), Set.of("S001-P001", "S001-P002"));
        assertThat(v.rows()).hasSize(1);
        assertThat(v.rows().get(0).values().safetyDays()).isEqualTo(10);
        assertThat(v.errors()).hasSize(1);
        assertThat(v.errors().get(0).reason()).isEqualTo("必须是整数（允许 0～60 的整数），当前为 7.5");
    }

    @Test
    void tooManyRows() {
        StringBuilder sb = new StringBuilder("门店编码,商品编码,安全库存天数,补货周期,最小起订量\n");
        for (int i = 0; i < 5001; i++) {
            sb.append("S001,P001,1,1,1\n");
        }
        assertThat(ImportParser.parse(csv(sb.toString()), false).rejectCode()).isEqualTo("TOO_MANY_ROWS");
    }
}

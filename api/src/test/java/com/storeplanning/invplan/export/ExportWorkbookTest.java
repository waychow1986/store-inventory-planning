package com.storeplanning.invplan.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.storeplanning.invplan.suggestion.SuggestionDto;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.List;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
import org.dhatim.fastexcel.reader.Sheet;
import org.junit.jupiter.api.Test;

/** 计划第 8 节“导出单元格内容”：表头上方 5 行信息、第 7 行表头、每条建议一行，状态中文，调整后数量没有时为空单元格。 */
class ExportWorkbookTest {

    private static SuggestionDto s(String store, String product, Integer adjusted, String status, String avg) {
        return new SuggestionDto(1, "20261220-01", store, "门店" + store, product, "商品" + product, 12, "2026-12-21", "2026-12-27", 70,
                avg, 5, 7, 10, 120, 108, false, adjusted, status, null, null, null, null);
    }

    @Test
    void cellsFollowThePlannedLayout() throws Exception {
        byte[] bytes = ExportWorkbook.build(new ExportWorkbook.Meta("20261220-01", 3, "门店 S001", "张敏", "2026-12-20 10:32:05"),
                List.of(s("S001", "P001", null, "PENDING", "10.00"), s("S001", "P002", 0, "ADJUSTED", "3.57"),
                        s("S001", "P003", 48, "CONFIRMED", "0.14")));
        try (ReadableWorkbook wb = new ReadableWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = wb.getFirstSheet();
            assertThat(sheet.getName()).isEqualTo("补货建议");
            List<Row> rows = sheet.read();
            assertThat(rows.get(0).getCellText(0) + "=" + rows.get(0).getCellText(1)).isEqualTo("批次号=20261220-01");
            assertThat(rows.get(1).getCellText(0) + "=" + rows.get(1).getCellText(1)).isEqualTo("参数版本=v3");
            assertThat(rows.get(2).getCellText(0) + "=" + rows.get(2).getCellText(1)).isEqualTo("筛选条件=门店 S001");
            assertThat(rows.get(3).getCellText(0) + "=" + rows.get(3).getCellText(1)).isEqualTo("导出人=张敏");
            assertThat(rows.get(4).getCellText(0) + "=" + rows.get(4).getCellText(1)).isEqualTo("导出时间=2026-12-20 10:32:05");
            Row header = rows.stream().filter(r -> r.getRowNum() == 7).findFirst().orElseThrow();
            assertThat(header.stream().map(c -> c.getText()).toList()).isEqualTo(ExportWorkbook.HEADER);
            List<Row> data = rows.stream().filter(r -> r.getRowNum() > 7).toList();
            assertThat(data).hasSize(3);
            Row first = data.get(0);
            assertThat(first.getCellText(0)).isEqualTo("S001");
            assertThat(first.getCellText(1)).isEqualTo("门店S001");
            assertThat(first.getCellText(2)).isEqualTo("P001");
            assertThat(first.getCellText(3)).isEqualTo("商品P001");
            assertThat(first.getCellAsNumber(4).orElseThrow().intValue()).isEqualTo(12);
            assertThat(first.getCellAsNumber(5).orElseThrow().intValue()).isEqualTo(120);
            assertThat(first.getCellAsNumber(6).orElseThrow().intValue()).isEqualTo(108);
            assertThat(first.getOptionalCell(7).map(c -> c.getText()).orElse("")).isEmpty();
            assertThat(first.getCellText(8)).isEqualTo("待确认");
            assertThat(first.getCellAsNumber(9).orElseThrow()).isEqualByComparingTo(new BigDecimal("10.00"));
            assertThat(first.getCellAsNumber(10).orElseThrow().intValue()).isEqualTo(5);
            assertThat(first.getCellAsNumber(11).orElseThrow().intValue()).isEqualTo(7);
            assertThat(first.getCellAsNumber(12).orElseThrow().intValue()).isEqualTo(10);
            assertThat(data.get(1).getCellAsNumber(7).orElseThrow().intValue()).isZero();
            assertThat(data.get(1).getCellText(8)).isEqualTo("已调整");
            assertThat(data.get(1).getCellAsNumber(9).orElseThrow()).isEqualByComparingTo(new BigDecimal("3.57"));
            assertThat(data.get(2).getCellAsNumber(7).orElseThrow().intValue()).isEqualTo(48);
            assertThat(data.get(2).getCellText(8)).isEqualTo("已确认");
        }
    }
}

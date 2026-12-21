package com.storeplanning.invplan.export;

import com.storeplanning.invplan.suggestion.SuggestionDto;
import com.storeplanning.invplan.suggestion.SuggestionStatus;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.List;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;

/**
 * 导出文件内容（计划 5.8）：第 1～5 行批次号、参数版本、筛选条件、导出人、导出时间；第 6 行空；第 7 行表头；之后每条建议一行。
 * 本期列中没有手机号、邮箱，不需要脱敏（SP-7）。
 */
public final class ExportWorkbook {
    public static final List<String> HEADER = List.of("门店编码", "门店名称", "商品编码", "商品名称", "当前库存", "建议库存", "建议补货量",
            "调整后数量", "状态", "日均预测需求", "安全库存天数", "补货周期", "最小起订量");

    public record Meta(String batchNo, int paramVersionNo, String filtersText, String exportedBy, String exportedAt) {
    }

    private ExportWorkbook() {
    }

    public static byte[] build(Meta meta, List<SuggestionDto> rows) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            Workbook wb = new Workbook(out, "invplan", "1.0");
            Worksheet ws = wb.newWorksheet("补货建议");
            String[][] head = {{"批次号", meta.batchNo()}, {"参数版本", "v" + meta.paramVersionNo()}, {"筛选条件", meta.filtersText()},
                    {"导出人", meta.exportedBy()}, {"导出时间", meta.exportedAt()}};
            for (int r = 0; r < head.length; r++) {
                ws.value(r, 0, head[r][0]);
                ws.style(r, 0).bold().set();
                ws.value(r, 1, head[r][1]);
            }
            int hr = 6;
            for (int c = 0; c < HEADER.size(); c++) {
                ws.value(hr, c, HEADER.get(c));
                ws.style(hr, c).bold().fillColor("F7F8FA").set();
            }
            int r = hr + 1;
            for (SuggestionDto s : rows) {
                ws.value(r, 0, s.storeCode());
                ws.value(r, 1, s.storeName());
                ws.value(r, 2, s.productCode());
                ws.value(r, 3, s.productName());
                ws.value(r, 4, s.currentStock());
                ws.value(r, 5, s.suggestedStock());
                ws.value(r, 6, s.suggestedQty());
                if (s.adjustedQty() != null) {
                    ws.value(r, 7, s.adjustedQty());
                }
                ws.value(r, 8, SuggestionStatus.label(s.status()));
                ws.value(r, 9, new BigDecimal(s.avgDailyDemand()));
                ws.style(r, 9).format("0.00").set();
                ws.value(r, 10, s.safetyDays());
                ws.value(r, 11, s.cycleDays());
                ws.value(r, 12, s.moq());
                r++;
            }
            ws.width(1, 14);
            ws.width(3, 22);
            ws.freezePane(0, hr + 1);
            wb.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }
}

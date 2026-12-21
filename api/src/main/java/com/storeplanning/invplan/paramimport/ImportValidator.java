package com.storeplanning.invplan.paramimport;

import com.storeplanning.invplan.param.ParamRules;
import com.storeplanning.invplan.param.ParamValues;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 逐行逐列校验，收集全部错误（计划 3.5 第 4 条）。 */
public final class ImportValidator {

    public record ValidRow(int rowNo, String storeCode, String productCode, ParamValues values) {
    }

    public record Result(List<ImportError> errors, List<ValidRow> rows, int errorRowCount) {
    }

    private ImportValidator() {
    }

    public static Result validate(List<ParsedFile.Row> rows, Set<String> stores, Set<String> products, Set<String> storeProducts) {
        List<ImportError> errors = new ArrayList<>();
        List<ValidRow> valid = new ArrayList<>();
        Map<String, List<Integer>> seen = new LinkedHashMap<>();
        for (ParsedFile.Row r : rows) {
            String sc = r.values().get(ImportColumns.STORE).strip();
            String pc = r.values().get(ImportColumns.PRODUCT).strip();
            if (!sc.isEmpty() && !pc.isEmpty()) {
                seen.computeIfAbsent(sc + "\u0000" + pc, k -> new ArrayList<>()).add(r.rowNo());
            }
        }
        for (ParsedFile.Row r : rows) {
            List<ImportError> rowErrors = new ArrayList<>();
            String rawStore = r.values().get(ImportColumns.STORE);
            String rawProduct = r.values().get(ImportColumns.PRODUCT);
            String sc = rawStore.strip();
            String pc = rawProduct.strip();
            if (sc.isEmpty()) {
                rowErrors.add(err(r, sc, pc, ImportColumns.STORE, "不能为空", rawStore));
            } else if (!stores.contains(sc)) {
                rowErrors.add(err(r, sc, pc, ImportColumns.STORE, "门店不存在", rawStore));
            }
            if (pc.isEmpty()) {
                rowErrors.add(err(r, sc, pc, ImportColumns.PRODUCT, "不能为空", rawProduct));
            } else if (!products.contains(pc)) {
                rowErrors.add(err(r, sc, pc, ImportColumns.PRODUCT, "商品不存在", rawProduct));
            } else if (stores.contains(sc) && !storeProducts.contains(sc + "-" + pc)) {
                rowErrors.add(err(r, sc, pc, ImportColumns.DUPLICATE, "该门店没有这个商品", rawStore + " " + rawProduct));
            }
            Integer[] vals = new Integer[3];
            String[] cols = {ImportColumns.SAFETY, ImportColumns.CYCLE, ImportColumns.MOQ};
            ParamRules.Field[] fields = ParamRules.Field.values();
            for (int i = 0; i < 3; i++) {
                String raw = r.values().get(cols[i]);
                ParamRules.Check c = ParamRules.checkText(fields[i], raw);
                if (c.ok()) {
                    vals[i] = c.value();
                } else if ("REQUIRED".equals(c.code())) {
                    rowErrors.add(err(r, sc, pc, cols[i], "不能为空", raw));
                } else {
                    rowErrors.add(err(r, sc, pc, cols[i], c.reason() + "（" + fields[i].allowed + "），当前为 " + raw.strip(), raw));
                }
            }
            List<Integer> dup = sc.isEmpty() || pc.isEmpty() ? List.of() : seen.get(sc + "\u0000" + pc);
            if (dup.size() > 1) {
                String lines = dup.stream().map(String::valueOf).collect(Collectors.joining("、"));
                rowErrors.add(err(r, sc, pc, ImportColumns.DUPLICATE, "同一门店商品在文件中重复出现（第 " + lines + " 行）",
                        rawStore + " " + rawProduct));
            }
            if (rowErrors.isEmpty()) {
                valid.add(new ValidRow(r.rowNo(), sc, pc, new ParamValues(vals[0], vals[1], vals[2])));
            }
            errors.addAll(rowErrors);
        }
        int errorRows = (int) errors.stream().map(ImportError::rowNo).distinct().count();
        return new Result(errors, valid, errorRows);
    }

    private static ImportError err(ParsedFile.Row r, String sc, String pc, String col, String reason, String raw) {
        return new ImportError(r.rowNo(), sc, pc, col, reason, raw);
    }
}

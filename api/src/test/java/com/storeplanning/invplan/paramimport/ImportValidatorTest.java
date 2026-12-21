package com.storeplanning.invplan.paramimport;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ImportValidatorTest {
    private static final Set<String> STORES = Set.of("S001", "S002");
    private static final Set<String> PRODUCTS = Set.of("P001", "P002", "P003");
    private static final Set<String> SP = Set.of("S001-P001", "S001-P002", "S001-P003", "S002-P001", "S002-P002", "S002-P003");

    private ImportValidator.Result run(String body) {
        ParsedFile p = ImportParser.parse(("门店编码,商品编码,安全库存天数,补货周期,最小起订量\n" + body).getBytes(StandardCharsets.UTF_8), false);
        return ImportValidator.validate(p.rows(), STORES, PRODUCTS, SP);
    }

    @Test
    void collectsAllErrorsPerRowAndColumn() {
        ImportValidator.Result r = run("S001,P009,5,7,0\n"
                + "S009,P001,75,0,-6\n"
                + "S001,P002,,一周,3\n"
                + "S002,P003,5,7,0\n");
        assertThat(r.errorRowCount()).isEqualTo(3);
        assertThat(r.errors()).extracting(e -> e.rowNo() + "|" + e.column() + "|" + e.reason()).containsExactly(
                "2|商品编码|商品不存在",
                "3|门店编码|门店不存在",
                "3|安全库存天数|需在 0～60 之间（允许 0～60 的整数），当前为 75",
                "3|补货周期|需在 1～30 之间（允许 1～30 的整数），当前为 0",
                "3|最小起订量|不能为负数（允许不小于 0 的整数），当前为 -6",
                "4|安全库存天数|不能为空",
                "4|补货周期|必须是整数（允许 1～30 的整数），当前为 一周");
        assertThat(r.rows()).hasSize(1);
    }

    @Test
    void duplicatesAreErrorsOnEveryOccurrence() {
        ImportValidator.Result r = run("S001,P001,5,7,0\nS001,P002,5,7,0\nS001,P001,6,7,0\n");
        assertThat(r.errors()).hasSize(2);
        assertThat(r.errors()).allSatisfy(e -> {
            assertThat(e.column()).isEqualTo("门店编码 + 商品编码");
            assertThat(e.reason()).isEqualTo("同一门店商品在文件中重复出现（第 2、4 行）");
        });
        assertThat(r.errorRowCount()).isEqualTo(2);
    }
}

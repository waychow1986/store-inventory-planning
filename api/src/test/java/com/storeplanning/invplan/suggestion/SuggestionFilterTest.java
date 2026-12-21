package com.storeplanning.invplan.suggestion;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** FR-029：复核筛选写入筛选条件文字末尾。 */
class SuggestionFilterTest {
    @Test
    void reviewFilterIsAppendedLast() {
        assertThat(new SuggestionFilter(1, "S010", "P01", "CONFIRMED", 7).describe("门店十"))
                .isEqualTo("门店 S010 门店十，商品 “P01”，状态 已确认，参数已变，建议复核");
        assertThat(new SuggestionFilter(1, null, null, null, 7).describe(null)).isEqualTo("参数已变，建议复核");
    }

    @Test
    void withoutReviewFilterTextIsUnchanged() {
        assertThat(new SuggestionFilter(1, null, null, null).describe(null)).isEqualTo("无（全部建议）");
        assertThat(new SuggestionFilter(1, "S001", null, "PENDING").describe("门店一")).isEqualTo("门店 S001 门店一，状态 待确认");
    }
}

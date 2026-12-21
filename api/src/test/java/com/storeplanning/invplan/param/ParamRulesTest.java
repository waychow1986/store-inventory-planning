package com.storeplanning.invplan.param;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.storeplanning.invplan.common.ApiException;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class ParamRulesTest {
    private final ObjectMapper om = new ObjectMapper();

    @Test
    void numbersWithinRangeAreAccepted() {
        assertThat(ParamRules.checkNumber(ParamRules.Field.SAFETY, new BigDecimal("0")).value()).isZero();
        assertThat(ParamRules.checkNumber(ParamRules.Field.SAFETY, new BigDecimal("60")).value()).isEqualTo(60);
        assertThat(ParamRules.checkNumber(ParamRules.Field.CYCLE, new BigDecimal("1")).value()).isEqualTo(1);
        assertThat(ParamRules.checkNumber(ParamRules.Field.CYCLE, new BigDecimal("30")).value()).isEqualTo(30);
        assertThat(ParamRules.checkNumber(ParamRules.Field.MOQ, new BigDecimal("0")).value()).isZero();
        assertThat(ParamRules.checkNumber(ParamRules.Field.SAFETY, new BigDecimal("10.0")).value()).isEqualTo(10);
    }

    @Test
    void outOfRangeAndFractionsAreRejected() {
        assertThat(ParamRules.checkNumber(ParamRules.Field.SAFETY, new BigDecimal("61")).code()).isEqualTo("OUT_OF_RANGE");
        assertThat(ParamRules.checkNumber(ParamRules.Field.SAFETY, new BigDecimal("-1")).code()).isEqualTo("OUT_OF_RANGE");
        assertThat(ParamRules.checkNumber(ParamRules.Field.CYCLE, new BigDecimal("0")).code()).isEqualTo("OUT_OF_RANGE");
        assertThat(ParamRules.checkNumber(ParamRules.Field.CYCLE, new BigDecimal("31")).code()).isEqualTo("OUT_OF_RANGE");
        assertThat(ParamRules.checkNumber(ParamRules.Field.MOQ, new BigDecimal("-6")).reason()).isEqualTo("不能为负数");
        assertThat(ParamRules.checkNumber(ParamRules.Field.MOQ, new BigDecimal("2147483648")).code()).isEqualTo("OUT_OF_RANGE");
        assertThat(ParamRules.checkNumber(ParamRules.Field.SAFETY, new BigDecimal("7.5")).code()).isEqualTo("NOT_INTEGER");
    }

    @Test
    void textCellsAreParsed() {
        assertThat(ParamRules.checkText(ParamRules.Field.SAFETY, " 12 ").value()).isEqualTo(12);
        assertThat(ParamRules.checkText(ParamRules.Field.SAFETY, "10.0").value()).isEqualTo(10);
        assertThat(ParamRules.checkText(ParamRules.Field.SAFETY, "").code()).isEqualTo("REQUIRED");
        assertThat(ParamRules.checkText(ParamRules.Field.SAFETY, null).code()).isEqualTo("REQUIRED");
        assertThat(ParamRules.checkText(ParamRules.Field.CYCLE, "一周").code()).isEqualTo("NOT_INTEGER");
        assertThat(ParamRules.checkText(ParamRules.Field.CYCLE, "7.5").code()).isEqualTo("NOT_INTEGER");
    }

    @Test
    void messagesNameTheFieldAndAllowedRange() {
        ParamRules.Check c = ParamRules.checkNumber(ParamRules.Field.SAFETY, new BigDecimal("75"));
        assertThat(ParamRules.fieldMessage(ParamRules.Field.SAFETY, c)).isEqualTo("安全库存天数需在 0～60 之间（允许 0～60 的整数）");
    }

    @Test
    void validateCollectsAllFieldErrors() throws Exception {
        try {
            ParamService.validate(om.readTree("{\"safetyDays\":75,\"cycleDays\":null,\"moq\":-5}"));
            throw new AssertionError("expected failure");
        } catch (ApiException e) {
            assertThat(e.code()).isEqualTo("VALIDATION_FAILED");
            assertThat(e.getMessage()).isEqualTo("保存不成功，请修改标红的字段。参数保持原值。");
            assertThat(e.fieldErrors()).extracting(f -> f.field() + ":" + f.code())
                    .containsExactly("safetyDays:OUT_OF_RANGE", "cycleDays:REQUIRED", "moq:OUT_OF_RANGE");
            assertThat(e.fieldErrors().get(1).message()).isEqualTo("补货周期不能为空");
        }
    }

    @Test
    void validateRejectsStringsBooleansAndFractions() throws Exception {
        try {
            ParamService.validate(om.readTree("{\"safetyDays\":\"10\",\"cycleDays\":true,\"moq\":7.5}"));
            throw new AssertionError("expected failure");
        } catch (ApiException e) {
            assertThat(e.fieldErrors()).extracting(f -> f.code()).containsOnly("NOT_INTEGER");
            assertThat(e.fieldErrors().get(2).message()).isEqualTo("最小起订量必须是整数（允许不小于 0 的整数）");
        }
    }

    @Test
    void validateAcceptsIntegralNumbers() throws Exception {
        assertThat(ParamService.validate(om.readTree("{\"safetyDays\":10.0,\"cycleDays\":7,\"moq\":0}")))
                .isEqualTo(new ParamValues(10, 7, 0));
    }

    /** 评审意见：超出 double 范围、超出 double 精度的数字都按字段错误返回（应用的 Jackson 按 BigDecimal 读小数）。 */
    @Test
    void hugeAndHighPrecisionNumbersAreFieldErrors() throws Exception {
        ObjectMapper app = new ObjectMapper().enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        try {
            ParamService.validate(app.readTree("{\"safetyDays\":1e400,\"cycleDays\":7.0000000000000001,\"moq\":1e-400}"));
            throw new AssertionError("expected failure");
        } catch (ApiException e) {
            assertThat(e.fieldErrors()).extracting(f -> f.field() + ":" + f.code())
                    .containsExactly("safetyDays:OUT_OF_RANGE", "cycleDays:NOT_INTEGER", "moq:NOT_INTEGER");
        }
        // 即使按 double 读成无穷大，也返回字段错误而不是未捕获的异常
        try {
            ParamService.validate(om.readTree("{\"safetyDays\":1e400,\"cycleDays\":7,\"moq\":0}"));
            throw new AssertionError("expected failure");
        } catch (ApiException e) {
            assertThat(e.fieldErrors()).extracting(f -> f.field() + ":" + f.code()).containsExactly("safetyDays:NOT_INTEGER");
        }
    }

    @Test
    void emptyStringIsRequired() throws Exception {
        try {
            ParamService.validate(om.readTree("{\"safetyDays\":\" \",\"cycleDays\":7,\"moq\":0}"));
            throw new AssertionError("expected failure");
        } catch (ApiException e) {
            assertThat(e.fieldErrors()).extracting(f -> f.code()).containsExactly("REQUIRED");
        }
    }
}

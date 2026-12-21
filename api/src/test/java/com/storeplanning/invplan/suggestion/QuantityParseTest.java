package com.storeplanning.invplan.suggestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.storeplanning.invplan.common.ApiException;
import org.junit.jupiter.api.Test;

class QuantityParseTest {
    private final ObjectMapper app = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private final ObjectMapper plain = new ObjectMapper();

    private String code(ObjectMapper om, String json) {
        try {
            SuggestionService.parseQuantity(om.readTree(json));
            return "OK";
        } catch (ApiException e) {
            assertThat(e.fieldErrors().get(0).field()).isEqualTo("quantity");
            return e.fieldErrors().get(0).code();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void integersAreAccepted() throws Exception {
        assertThat(SuggestionService.parseQuantity(app.readTree("{\"quantity\":48}"))).isEqualTo(48);
        assertThat(SuggestionService.parseQuantity(app.readTree("{\"quantity\":48.0}"))).isEqualTo(48);
    }

    /** 评审意见：超出 double 精度的小数不当作整数；超出范围的数字是字段错误，不是未捕获的异常。 */
    @Test
    void hugeAndHighPrecisionNumbersAreFieldErrors() {
        assertThat(code(app, "{\"quantity\":7.0000000000000001}")).isEqualTo("NOT_INTEGER");
        assertThat(code(app, "{\"quantity\":1e400}")).isEqualTo("NOT_INTEGER");
        assertThat(code(app, "{\"quantity\":1e-400}")).isEqualTo("NOT_INTEGER");
        assertThat(code(plain, "{\"quantity\":1e400}")).isEqualTo("NOT_INTEGER");
        assertThatThrownBy(() -> SuggestionService.parseQuantity(app.readTree("{\"quantity\":-1}")))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.fieldErrors().get(0).code()).isEqualTo("NEGATIVE"));
    }
}

package com.storeplanning.invplan.reference;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PresetDataFormulaTest {

    @Test
    void presetHasTenStoresThirtyProductsAndFourMissing() {
        assertThat(PresetDataFormula.STORES).hasSize(10);
        assertThat(PresetDataFormula.PRODUCTS).hasSize(30);
        int configured = 0;
        for (int s = 0; s < 10; s++) {
            for (int p = 0; p < 30; p++) {
                if (PresetDataFormula.hasParam(s, p)) {
                    configured++;
                    assertThat(PresetDataFormula.safetyDays(s, p)).isBetween(3, 14);
                    assertThat(PresetDataFormula.cycleDays(s, p)).isIn(3, 5, 7, 10, 14);
                    assertThat(PresetDataFormula.moq(s, p)).isIn(0, 6, 12, 24, 48);
                }
                assertThat(PresetDataFormula.currentStock(s, p)).isGreaterThanOrEqualTo(0);
            }
        }
        assertThat(configured).isEqualTo(296);
    }

    @Test
    void forecastIsDeterministicAndNonNegative() {
        LocalDate d = LocalDate.of(2026, 12, 20);
        for (int i = 0; i < 60; i++) {
            int a = PresetDataFormula.forecast(3, 7, d.plusDays(i));
            assertThat(a).isGreaterThanOrEqualTo(0).isEqualTo(PresetDataFormula.forecast(3, 7, d.plusDays(i)));
        }
    }

    @Test
    void matchesPrototypeFormula() {
        // 原型 data.js：S001-P001 safety = 3 + floor(rnd(0,0)*12)
        double x = Math.sin(7.7) * 10000;
        int expected = 3 + (int) Math.floor((x - Math.floor(x)) * 12);
        assertThat(PresetDataFormula.safetyDays(0, 0)).isEqualTo(expected);
    }
}

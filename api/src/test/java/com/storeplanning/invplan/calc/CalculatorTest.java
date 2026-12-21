package com.storeplanning.invplan.calc;

import static org.assertj.core.api.Assertions.assertThat;

import com.storeplanning.invplan.param.ParamValues;
import org.junit.jupiter.api.Test;

class CalculatorTest {

    @Test
    void suggestedStockRoundsUp() {
        // 预测和 10，周期 3：日均 3.3333；建议库存 = 10 × (2+3) / 3 = 16.67 → 17
        Calculator.Outcome o = Calculator.calculate(new ParamValues(2, 3, 0), 0, 10);
        assertThat(o.suggestedStock()).isEqualTo(17);
        assertThat(o.avgDailyDemand().toPlainString()).isEqualTo("3.3333");
        assertThat(o.suggestedQty()).isEqualTo(17);
    }

    @Test
    void exactDivisionIsNotRoundedUp() {
        Calculator.Outcome o = Calculator.calculate(new ParamValues(4, 5, 0), 0, 50);
        assertThat(o.suggestedStock()).isEqualTo(90);
    }

    @Test
    void replenishmentIsZeroWhenStockCoversSuggestion() {
        Calculator.Outcome o = Calculator.calculate(new ParamValues(2, 3, 12), 17, 10);
        assertThat(o.suggestedQty()).isZero();
        assertThat(o.moqApplied()).isFalse();
        assertThat(Calculator.calculate(new ParamValues(2, 3, 12), 30, 10).suggestedQty()).isZero();
    }

    @Test
    void positiveShortfallBelowMoqUsesMoq() {
        Calculator.Outcome o = Calculator.calculate(new ParamValues(2, 3, 12), 10, 10);
        assertThat(o.suggestedQty()).isEqualTo(12);
        assertThat(o.moqApplied()).isTrue();
    }

    @Test
    void shortfallAtOrAboveMoqIsKept() {
        assertThat(Calculator.calculate(new ParamValues(2, 3, 7), 10, 10).suggestedQty()).isEqualTo(7);
        assertThat(Calculator.calculate(new ParamValues(2, 3, 7), 10, 10).moqApplied()).isFalse();
        assertThat(Calculator.calculate(new ParamValues(2, 3, 6), 10, 10).suggestedQty()).isEqualTo(7);
    }

    @Test
    void zeroMoqAndZeroDemand() {
        assertThat(Calculator.calculate(new ParamValues(0, 1, 0), 0, 0).suggestedQty()).isZero();
        assertThat(Calculator.calculate(new ParamValues(60, 30, 0), 5, 900).suggestedStock()).isEqualTo(2700);
    }
}

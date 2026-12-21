package com.storeplanning.invplan.calc;

import com.storeplanning.invplan.param.ParamValues;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 计算公式（FR-053、计划 5.3）：
 * 日均预测需求 = 未来补货周期天的预测之和 ÷ 补货周期；建议库存 = 日均 ×（安全库存天数 + 补货周期）向上取整（整数运算）；
 * 补货量 = 建议库存 − 当前库存，≤0 取 0；大于 0 且小于最小起订量取最小起订量。
 */
public final class Calculator {

    public record Outcome(int forecastSum, BigDecimal avgDailyDemand, int suggestedStock, int suggestedQty, boolean moqApplied) {
    }

    private Calculator() {
    }

    public static Outcome calculate(ParamValues p, int currentStock, int forecastSum) {
        long s = p.safetyDays();
        long c = p.cycleDays();
        long suggested = (forecastSum * (s + c) + c - 1) / c;
        long raw = suggested - currentStock;
        long qty;
        boolean moqApplied = false;
        if (raw <= 0) {
            qty = 0;
        } else if (raw < p.moq()) {
            qty = p.moq();
            moqApplied = true;
        } else {
            qty = raw;
        }
        BigDecimal avg = BigDecimal.valueOf(forecastSum).divide(BigDecimal.valueOf(c), 4, RoundingMode.HALF_UP);
        return new Outcome(forecastSum, avg, Math.toIntExact(suggested), Math.toIntExact(qty), moqApplied);
    }
}

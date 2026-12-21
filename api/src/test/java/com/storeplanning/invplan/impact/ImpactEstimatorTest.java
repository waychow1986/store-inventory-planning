package com.storeplanning.invplan.impact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.storeplanning.invplan.calc.Calculator;
import com.storeplanning.invplan.param.ParamValues;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 估算口径（BR-2、BR-3、AC6、AC16）：与真实计算调用同一公式、同一输入。 */
class ImpactEstimatorTest {

    private static Integer[] forecast(int perDay) {
        Integer[] f = new Integer[30];
        Arrays.fill(f, perDay);
        return f;
    }

    private static final ParamValues BATCH = new ParamValues(2, 7, 10);
    private static final ImpactEstimator.BatchSuggestion SUG =
            new ImpactEstimator.BatchSuggestion(20, BATCH, 36, 16, "CONFIRMED");

    @Test
    void afterUsesBatchStockAndForecastWithNewParams() {
        ParamValues after = new ParamValues(5, 7, 10);
        ImpactItem i = ImpactEstimator.compute(new ImpactEstimator.Change("S001", "P001", null, BATCH, after), "门店", "商品", SUG, 999,
                forecast(4));
        Calculator.Outcome expected = Calculator.calculate(after, 20, 28);
        assertThat(i.inBatch()).isTrue();
        assertThat(i.currentStock()).isEqualTo(20);
        assertThat(i.qtyBefore()).isEqualTo(16);
        assertThat(i.suggestedStockBefore()).isEqualTo(36);
        assertThat(i.qtyAfter()).isEqualTo(expected.suggestedQty());
        assertThat(i.suggestedStockAfter()).isEqualTo(expected.suggestedStock());
        assertThat(i.qtyDiff()).isEqualTo(expected.suggestedQty() - 16);
        assertThat(i.qtyChanged()).isTrue();
        assertThat(i.batchParams()).isEqualTo(BATCH);
        assertThat(i.suggestionStatus()).isEqualTo("CONFIRMED");
    }

    @Test
    void sameQuantityIsNotCountedAsChanged() {
        // 只改起订量，补货量本来就大于起订量：建议补货量不变
        ParamValues after = new ParamValues(2, 7, 11);
        Calculator.Outcome before = Calculator.calculate(BATCH, 20, 28);
        ImpactEstimator.BatchSuggestion s = new ImpactEstimator.BatchSuggestion(20, BATCH, before.suggestedStock(), before.suggestedQty(), "PENDING");
        ImpactItem i = ImpactEstimator.compute(new ImpactEstimator.Change("S001", "P001", 3, BATCH, after), "门店", "商品", s, 20, forecast(4));
        assertThat(i.qtyAfter()).isEqualTo(i.qtyBefore());
        assertThat(i.qtyDiff()).isZero();
        assertThat(i.qtyChanged()).isFalse();
        assertThat(i.rowNo()).isEqualTo(3);
    }

    @Test
    void notInBatchUsesCurrentStockAndCountsAsNewlyIncluded() {
        ParamValues after = new ParamValues(3, 5, 0);
        ImpactItem i = ImpactEstimator.compute(new ImpactEstimator.Change("S003", "P017", null, null, after), "门店", "商品", null, 12,
                forecast(2));
        assertThat(i.inBatch()).isFalse();
        assertThat(i.qtyBefore()).isNull();
        assertThat(i.qtyDiff()).isNull();
        assertThat(i.currentStock()).isEqualTo(12);
        assertThat(i.qtyAfter()).isEqualTo(Calculator.calculate(after, 12, 10).suggestedQty());
        assertThat(i.qtyChanged()).isTrue();
        assertThat(i.batchParams()).isNull();
        assertThat(i.suggestionStatus()).isNull();
    }

    @Test
    void missingForecastWithinNewCycleFails() {
        Integer[] f = forecast(1);
        f[9] = null;
        ParamValues after = new ParamValues(2, 10, 0);
        assertThatThrownBy(() -> ImpactEstimator.compute(new ImpactEstimator.Change("S001", "P001", null, BATCH, after), "a", "b", SUG, 1, f))
                .isInstanceOf(ImpactEstimateException.class);
        // 周期 9 天时第 10 天缺少不影响
        assertThat(ImpactEstimator.compute(new ImpactEstimator.Change("S001", "P001", null, BATCH, new ParamValues(2, 9, 0)), "a", "b",
                SUG, 1, f).qtyAfter()).isNotNull();
    }

    @Test
    void withoutCompareBatchOnlyListsTheChange() {
        ImpactItem i = ImpactEstimator.noBatch(new ImpactEstimator.Change("S001", "P001", null, BATCH, new ParamValues(1, 2, 3)), "门店", "商品");
        assertThat(i.inBatch()).isFalse();
        assertThat(i.qtyAfter()).isNull();
        assertThat(i.qtyBefore()).isNull();
        assertThat(i.currentStock()).isNull();
        assertThat(i.qtyChanged()).isFalse();
        assertThat(i.before()).isEqualTo(BATCH);
    }

    @Test
    void importImpactTotals() {
        ImpactItem changed = ImpactEstimator.compute(new ImpactEstimator.Change("S001", "P001", 2, BATCH, new ParamValues(5, 7, 10)), "门店1",
                "商品1", SUG, 20, forecast(4));
        ImpactItem newly = ImpactEstimator.compute(new ImpactEstimator.Change("S002", "P001", 3, null, new ParamValues(3, 5, 0)), "门店2",
                "商品1", null, 12, forecast(2));
        PreviewService.ImportImpact t = PreviewService.importImpact(List.of(changed, newly));
        assertThat(t.changedCount()).isEqualTo(2);
        assertThat(t.newlyIncludedCount()).isEqualTo(1);
        assertThat(t.unchangedQtyCount()).isZero();
        assertThat(t.qtyBeforeTotal()).isEqualTo(16);
        assertThat(t.qtyAfterTotal()).isEqualTo(changed.qtyAfter() + newly.qtyAfter());
        assertThat(t.qtyDiffTotal()).isEqualTo(t.qtyAfterTotal() - 16);
        assertThat(t.confirmedCount()).isEqualTo(1);
        List<PreviewService.CodeCount> stores = PreviewService.codeCounts(List.of(newly, changed), true);
        assertThat(stores).extracting(PreviewService.CodeCount::code).containsExactly("S001", "S002");
        assertThat(PreviewService.codeCounts(List.of(newly, changed), false))
                .containsExactly(new PreviewService.CodeCount("P001", "商品1", 2));
    }
}

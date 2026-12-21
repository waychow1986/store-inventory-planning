package com.storeplanning.invplan.param;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** BR-6：首次用上的批次。 */
class FirstUseResolverTest {
    private static FirstUseResolver.Batch b(long id, String status, int v) {
        return new FirstUseResolver.Batch(id, "B" + id, status, v);
    }

    @Test
    void firstNonSkippedBatchLockingTheRevisionIsUsed() {
        FirstUseResolver.FirstUse u = FirstUseResolver.resolve(5, List.of(1, 5),
                List.of(b(1, "SUCCEEDED", 4), b(2, "SKIPPED", 5), b(3, "RUNNING", 6), b(4, "SUCCEEDED", 7)));
        assertThat(u).isEqualTo(new FirstUseResolver.FirstUse("USED", "B3", "RUNNING"));
    }

    @Test
    void failedBatchCountsAsUsed() {
        assertThat(FirstUseResolver.resolve(5, List.of(5), List.of(b(9, "FAILED", 5))))
                .isEqualTo(new FirstUseResolver.FirstUse("USED", "B9", "FAILED"));
    }

    @Test
    void notYetUsedWhenNoLaterBatchAndNoLaterRevision() {
        assertThat(FirstUseResolver.resolve(5, List.of(1, 5), List.of(b(1, "SUCCEEDED", 4))).kind()).isEqualTo("NOT_YET_USED");
        assertThat(FirstUseResolver.resolve(5, List.of(5), List.of(b(2, "SKIPPED", 6))).kind()).isEqualTo("NOT_YET_USED");
    }

    @Test
    void supersededWhenReplacedBeforeAnyBatch() {
        // v5 与 v8 之间的批次只锁了 v4、v9：v5 被 v8 替代；v8 由锁 v9 的批次用上
        List<FirstUseResolver.Batch> batches = List.of(b(1, "SUCCEEDED", 4), b(2, "SUCCEEDED", 9));
        assertThat(FirstUseResolver.resolve(5, List.of(5, 8), batches).kind()).isEqualTo("SUPERSEDED");
        assertThat(FirstUseResolver.resolve(8, List.of(5, 8), batches)).isEqualTo(new FirstUseResolver.FirstUse("USED", "B2", "SUCCEEDED"));
    }

    @Test
    void laterRevisionOfAnySourceBoundsTheRange() {
        // v6 为测试恢复（同样改变现行参数）：锁 v7 的批次用的是 v6 的值，不算用上 v5
        assertThat(FirstUseResolver.resolve(5, List.of(5, 6), List.of(b(1, "SUCCEEDED", 7))).kind()).isEqualTo("SUPERSEDED");
    }
}

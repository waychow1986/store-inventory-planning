package com.storeplanning.invplan.param;

import java.util.List;

/**
 * 首次用上的批次（BR-6，计划 5.4）：对版本 v 的一条修订，next = 同一门店商品版本号大于 v 的最小修订版本（任何来源）；
 * 首次用上它的批次 = 非跳过批次中锁定版本 ≥ v 且（next 为空或 &lt; next）的、创建顺序（id）最早的一个。
 * 没有时：next 不为空为“已被后续修改替代”，否则“尚未被计算批次使用”。
 */
public final class FirstUseResolver {

    public record Batch(long id, String batchNo, String status, int paramVersionNo) {
    }

    public record FirstUse(String kind, String batchNo, String batchStatus) {
        public static final String USED = "USED";
        public static final String NOT_YET_USED = "NOT_YET_USED";
        public static final String SUPERSEDED = "SUPERSEDED";
    }

    private FirstUseResolver() {
    }

    /** sortedVersions：该门店商品全部修订的版本号（升序）；batches：非跳过批次（按 id 升序）。 */
    public static FirstUse resolve(int version, List<Integer> sortedVersions, List<Batch> batches) {
        Integer next = null;
        for (int x : sortedVersions) {
            if (x > version) {
                next = x;
                break;
            }
        }
        for (Batch b : batches) {
            if ("SKIPPED".equals(b.status())) {
                continue;
            }
            if (b.paramVersionNo() >= version && (next == null || b.paramVersionNo() < next)) {
                return new FirstUse(FirstUse.USED, b.batchNo(), b.status());
            }
        }
        return next == null ? new FirstUse(FirstUse.NOT_YET_USED, null, null) : new FirstUse(FirstUse.SUPERSEDED, null, null);
    }
}

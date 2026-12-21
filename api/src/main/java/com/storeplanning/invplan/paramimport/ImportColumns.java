package com.storeplanning.invplan.paramimport;

import java.util.List;

public final class ImportColumns {
    public static final String STORE = "门店编码";
    public static final String PRODUCT = "商品编码";
    public static final String SAFETY = "安全库存天数";
    public static final String CYCLE = "补货周期";
    public static final String MOQ = "最小起订量";
    public static final String DUPLICATE = "门店编码 + 商品编码";
    public static final List<String> REQUIRED = List.of(STORE, PRODUCT, SAFETY, CYCLE, MOQ);
    public static final long MAX_BYTES = 10L * 1024 * 1024;
    public static final int MAX_ROWS = 5000;

    private ImportColumns() {
    }
}

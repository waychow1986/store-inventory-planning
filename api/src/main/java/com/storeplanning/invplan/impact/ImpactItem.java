package com.storeplanning.invplan.impact;

import com.storeplanning.invplan.param.ParamValues;

/** 一个门店商品的影响（计划 3.1 ImpactItem；BR-2、BR-3）。 */
public record ImpactItem(String storeCode, String storeName, String productCode, String productName, Integer rowNo,
                         ParamValues before, ParamValues after, boolean inBatch, ParamValues batchParams, Integer currentStock,
                         Integer suggestedStockBefore, Integer suggestedStockAfter, Integer qtyBefore, Integer qtyAfter,
                         Integer qtyDiff, boolean qtyChanged, String suggestionStatus) {
}

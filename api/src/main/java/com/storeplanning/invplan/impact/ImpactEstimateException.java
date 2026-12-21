package com.storeplanning.invplan.impact;

/** 影响估算失败（缺少需求预测、测试开关等）；调用方只记异常类名，不记内容（SEC-3）。 */
public class ImpactEstimateException extends RuntimeException {
    public ImpactEstimateException(String message) {
        super(message);
    }
}

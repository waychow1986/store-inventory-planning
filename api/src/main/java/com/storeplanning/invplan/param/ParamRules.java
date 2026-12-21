package com.storeplanning.invplan.param;

import java.math.BigDecimal;

/** 三项参数的校验规则：单条保存与导入共用。 */
public final class ParamRules {

    public enum Field {
        SAFETY("safetyDays", "安全库存天数", 0, 60, "允许 0～60 的整数"),
        CYCLE("cycleDays", "补货周期", 1, 30, "允许 1～30 的整数"),
        MOQ("moq", "最小起订量", 0, Integer.MAX_VALUE, "允许不小于 0 的整数");

        public final String key;
        public final String label;
        public final long min;
        public final long max;
        public final String allowed;

        Field(String key, String label, long min, long max, String allowed) {
            this.key = key;
            this.label = label;
            this.min = min;
            this.max = max;
            this.allowed = allowed;
        }

        public String rangeReason() {
            if (this == MOQ) {
                return "不能为负数";
            }
            return "需在 " + min + "～" + max + " 之间";
        }
    }

    /** 校验结果：value 有值即通过；否则 code + 原因（不含字段名）。 */
    public record Check(Integer value, String code, String reason) {
        public boolean ok() {
            return value != null;
        }
    }

    private ParamRules() {
    }

    /** 对一个数值（已确认是数字）做整数与范围校验。 */
    public static Check checkNumber(Field f, BigDecimal n) {
        BigDecimal stripped = n.stripTrailingZeros();
        if (stripped.scale() > 0) {
            return new Check(null, "NOT_INTEGER", "必须是整数");
        }
        if (n.compareTo(BigDecimal.valueOf(f.min)) < 0) {
            return new Check(null, "OUT_OF_RANGE", f.rangeReason());
        }
        if (n.compareTo(BigDecimal.valueOf(f.max)) > 0) {
            return new Check(null, "OUT_OF_RANGE", f == Field.MOQ ? "超出允许的范围" : f.rangeReason());
        }
        return new Check(n.intValueExact(), null, null);
    }

    /** 文本形式的取值（导入单元格）：去首尾空格；空 → REQUIRED；数字 → 整数与范围；其他 → NOT_INTEGER。 */
    public static Check checkText(Field f, String raw) {
        String v = raw == null ? "" : raw.trim();
        if (v.isEmpty()) {
            return new Check(null, "REQUIRED", "不能为空");
        }
        if (!v.matches("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?")) {
            return new Check(null, "NOT_INTEGER", "必须是整数");
        }
        try {
            return checkNumber(f, new BigDecimal(v));
        } catch (NumberFormatException | ArithmeticException e) {
            return new Check(null, "NOT_INTEGER", "必须是整数");
        }
    }

    /** 页面/接口上显示的完整提示：字段名 + 原因 +（允许范围）。 */
    public static String fieldMessage(Field f, Check c) {
        return f.label + c.reason() + "（" + f.allowed + "）";
    }
}

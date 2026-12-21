package com.storeplanning.invplan.reference;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * 预置数据的确定性公式（与已批准原型 data.js 同口径）：10 个门店 × 30 个商品，4 个门店商品不设参数。
 * 用 StrictMath 保证任何 JVM 上结果相同。
 */
public final class PresetDataFormula {

    public record Item(String code, String name) {
    }

    public static final List<Item> STORES = List.of(
            new Item("S001", "上海徐汇店"), new Item("S002", "上海浦东店"), new Item("S003", "上海静安店"),
            new Item("S004", "杭州西湖店"), new Item("S005", "杭州滨江店"), new Item("S006", "南京新街口店"),
            new Item("S007", "苏州园区店"), new Item("S008", "宁波鄞州店"), new Item("S009", "无锡梁溪店"),
            new Item("S010", "合肥蜀山店"));

    public static final List<Item> PRODUCTS = List.of(
            new Item("P001", "纯牛奶 250ml×12"), new Item("P002", "酸奶 原味 1kg"), new Item("P003", "全麦吐司 400g"),
            new Item("P004", "鸡蛋 30枚"), new Item("P005", "东北大米 5kg"), new Item("P006", "花生油 5L"),
            new Item("P007", "生抽酱油 500ml"), new Item("P008", "挂面 1kg"), new Item("P009", "速冻水饺 1kg"),
            new Item("P010", "矿泉水 550ml×24"), new Item("P011", "橙汁 1L"), new Item("P012", "可乐 330ml×6"),
            new Item("P013", "薯片 原味 135g"), new Item("P014", "苏打饼干 400g"), new Item("P015", "巧克力 黑 100g"),
            new Item("P016", "抽纸 3层×10包"), new Item("P017", "洗衣液 2kg"), new Item("P018", "洗洁精 1.5kg"),
            new Item("P019", "牙膏 120g"), new Item("P020", "洗发水 750ml"), new Item("P021", "沐浴露 750ml"),
            new Item("P022", "卫生巾 日用 10片"), new Item("P023", "垃圾袋 3卷"), new Item("P024", "保鲜膜 30m"),
            new Item("P025", "电池 5号×4"), new Item("P026", "咖啡 速溶 30条"), new Item("P027", "绿茶 250g"),
            new Item("P028", "燕麦片 1kg"), new Item("P029", "蜂蜜 500g"), new Item("P030", "坚果礼盒 750g"));

    /** 故意不设参数的门店商品。 */
    public static final Set<String> MISSING = Set.of("S003-P017", "S005-P022", "S008-P009", "S010-P030");

    private static final int[] CYCLES = {3, 5, 7, 7, 10, 14};
    private static final int[] MOQS = {0, 6, 12, 12, 24, 48};

    private PresetDataFormula() {
    }

    static double rnd(double a, double b) {
        double x = StrictMath.sin(a * 131.7 + b * 17.31 + 7.7) * 10000;
        return x - StrictMath.floor(x);
    }

    public static int safetyDays(int s, int p) {
        return 3 + (int) StrictMath.floor(rnd(s, p) * 12);
    }

    public static int cycleDays(int s, int p) {
        return CYCLES[(int) StrictMath.floor(rnd(p, s + 3) * 6)];
    }

    public static int moq(int s, int p) {
        return MOQS[(int) StrictMath.floor(rnd(s + 9, p + 2) * 6)];
    }

    private static int base(int p) {
        return 4 + (int) StrictMath.floor(rnd(p + 1, 1) * 40);
    }

    private static double factor(int s) {
        return 0.6 + rnd(s + 1, 2) * 0.9;
    }

    public static int currentStock(int s, int p) {
        return (int) StrictMath.floor(rnd(s + 5, p + 11) * base(p) * factor(s) * 14);
    }

    /** 某一业务日期的预测需求：按日期滚动，同一日期永远得到同一个值。 */
    public static int forecast(int s, int p, LocalDate date) {
        long d = Math.floorMod(date.toEpochDay(), 997);
        double v = base(p) * factor(s) * (0.75 + rnd(s * 31 + p, d) * 0.5);
        return (int) Math.max(0, StrictMath.round(v));
    }

    public static boolean hasParam(int s, int p) {
        return !MISSING.contains(STORES.get(s).code() + "-" + PRODUCTS.get(p).code());
    }

    public static int storeIndex(String code) {
        for (int i = 0; i < STORES.size(); i++) {
            if (STORES.get(i).code().equals(code)) {
                return i;
            }
        }
        return -1;
    }

    public static int productIndex(String code) {
        for (int i = 0; i < PRODUCTS.size(); i++) {
            if (PRODUCTS.get(i).code().equals(code)) {
                return i;
            }
        }
        return -1;
    }
}

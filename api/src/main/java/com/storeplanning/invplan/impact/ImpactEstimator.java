package com.storeplanning.invplan.impact;

import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.batch.BatchRepository;
import com.storeplanning.invplan.batch.BatchRow;
import com.storeplanning.invplan.calc.Calculator;
import com.storeplanning.invplan.param.ParamValues;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 影响估算（计划 5.2；BR-1～BR-3）：对比批次 = 最近成功批次；每个门店商品用该批记下的当前库存（该批没有它时用现在的当前库存，A-1）、
 * 该批计算日期起“新补货周期”天的需求预测，调用与真实计算相同的 {@link Calculator#calculate} 得出“改后”；“改前”取该批建议。
 * 只读，不写任何数据。
 */
@Component
public class ImpactEstimator {
    private final JdbcTemplate jdbc;
    private final BatchRepository batches;
    private final EstimateTestSwitches switches;

    public ImpactEstimator(JdbcTemplate jdbc, BatchRepository batches, EstimateTestSwitches switches) {
        this.jdbc = jdbc;
        this.batches = batches;
        this.switches = switches;
    }

    /** 要估算的一项修改：before 为预览时现值（缺少参数为 null）。 */
    public record Change(String storeCode, String productCode, Integer rowNo, ParamValues before, ParamValues after) {
    }

    /** 对比批次中该门店商品的建议。 */
    public record BatchSuggestion(int currentStock, ParamValues params, int suggestedStock, int suggestedQty, String status) {
    }

    public record Estimate(BatchRow compareBatch, List<ImpactItem> items) {
    }

    public Estimate estimate(List<Change> changes, CurrentPlanner planner) {
        String login = planner == null ? null : planner.loginName();
        if (switches.failure().on(login)) {
            throw new ImpactEstimateException("测试开关：影响估算失败");
        }
        BatchRow batch = switches.noSuccessfulBatch().on(login) ? null : batches.latestSuccessful().orElse(null);
        Map<String, String> storeNames = names("store");
        Map<String, String> productNames = names("product");
        List<ImpactItem> out = new ArrayList<>(changes.size());
        if (batch == null || batch.calcDate() == null) {
            for (Change c : changes) {
                out.add(noBatch(c, storeNames.get(c.storeCode()), productNames.get(c.productCode())));
            }
            return new Estimate(null, out);
        }
        LocalDate calcDate = batch.calcDate();
        Map<String, BatchSuggestion> sug = new HashMap<>();
        jdbc.query("SELECT store_code, product_code, current_stock, safety_days, cycle_days, moq, suggested_stock, suggested_qty, status"
                + " FROM suggestion WHERE batch_id = ?", rs -> {
                    sug.put(rs.getString(1) + "-" + rs.getString(2), new BatchSuggestion(rs.getInt(3),
                            new ParamValues(rs.getInt(4), rs.getInt(5), rs.getInt(6)), rs.getInt(7), rs.getInt(8), rs.getString(9)));
                }, batch.id());
        Map<String, Integer> stock = new HashMap<>();
        jdbc.query("SELECT store_code, product_code, current_stock FROM store_product",
                rs -> {
                    stock.put(rs.getString(1) + "-" + rs.getString(2), rs.getInt(3));
                });
        Map<String, Integer[]> fc = new HashMap<>();
        jdbc.query("SELECT store_code, product_code, forecast_date, quantity FROM demand_forecast WHERE forecast_date BETWEEN ? AND ?",
                rs -> {
                    String k = rs.getString(1) + "-" + rs.getString(2);
                    int d = (int) (rs.getDate(3).toLocalDate().toEpochDay() - calcDate.toEpochDay());
                    fc.computeIfAbsent(k, x -> new Integer[30])[d] = rs.getInt(4);
                }, Date.valueOf(calcDate), Date.valueOf(calcDate.plusDays(29)));
        for (Change c : changes) {
            String k = c.storeCode() + "-" + c.productCode();
            out.add(compute(c, storeNames.get(c.storeCode()), productNames.get(c.productCode()), sug.get(k), stock.get(k), fc.get(k)));
        }
        return new Estimate(batch, out);
    }

    private Map<String, String> names(String table) {
        Map<String, String> m = new HashMap<>();
        jdbc.query("SELECT code, name FROM " + ("store".equals(table) ? "store" : "product"), rs -> {
            m.put(rs.getString(1), rs.getString(2));
        });
        return m;
    }

    /** 没有对比批次：只列门店商品与参数，估算列为空（ERR-4、AC7）。 */
    static ImpactItem noBatch(Change c, String storeName, String productName) {
        return new ImpactItem(c.storeCode(), storeName, c.productCode(), productName, c.rowNo(), c.before(), c.after(), false, null,
                null, null, null, null, null, null, false, null);
    }

    /**
     * 一个门店商品的估算（纯函数，便于单元测试）。forecast 为自计算日期起逐日预测（下标为天数偏移，null 表示缺少），
     * 缺少“新补货周期”内任何一天时估算失败，与计算失败同一口径。
     */
    static ImpactItem compute(Change c, String storeName, String productName, BatchSuggestion s, Integer nowStock, Integer[] forecast) {
        ParamValues p = c.after();
        int sum = 0;
        for (int d = 0; d < p.cycleDays(); d++) {
            if (forecast == null || forecast[d] == null) {
                throw new ImpactEstimateException("缺少需求预测");
            }
            sum += forecast[d];
        }
        boolean inBatch = s != null;
        Integer stock = inBatch ? Integer.valueOf(s.currentStock()) : nowStock;
        if (stock == null) {
            throw new ImpactEstimateException("缺少当前库存");
        }
        Calculator.Outcome o = Calculator.calculate(p, stock, sum);
        Integer qtyBefore = inBatch ? s.suggestedQty() : null;
        Integer diff = inBatch ? o.suggestedQty() - s.suggestedQty() : null;
        boolean changed = !inBatch || o.suggestedQty() != s.suggestedQty();
        return new ImpactItem(c.storeCode(), storeName, c.productCode(), productName, c.rowNo(), c.before(), p, inBatch,
                inBatch ? s.params() : null, stock, inBatch ? s.suggestedStock() : null, o.suggestedStock(), qtyBefore,
                o.suggestedQty(), diff, changed, inBatch ? s.status() : null);
    }
}

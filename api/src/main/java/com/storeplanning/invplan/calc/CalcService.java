package com.storeplanning.invplan.calc;

import com.storeplanning.invplan.cache.ParamVersionCache;
import com.storeplanning.invplan.messaging.CalcMessages;
import com.storeplanning.invplan.param.ParamValues;
import com.storeplanning.invplan.reference.ForecastSeeder;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 按锁定版本 N 的参数、当前库存与预置预测计算一批的全部建议（不写库）。 */
@Service
public class CalcService {
    private final JdbcTemplate jdbc;
    private final ParamVersionCache cache;
    private final ForecastSeeder forecasts;

    public CalcService(JdbcTemplate jdbc, ParamVersionCache cache, ForecastSeeder forecasts) {
        this.jdbc = jdbc;
        this.cache = cache;
        this.forecasts = forecasts;
    }

    public static class MissingForecastException extends RuntimeException {
        public MissingForecastException(String key) {
            super("缺少预测：" + key);
        }
    }

    public CalcMessages.Result compute(long batchId, String batchNo, int versionNo, LocalDate calcDate) {
        forecasts.ensure(calcDate);
        Map<String, ParamValues> params = cache.get(versionNo);
        Map<String, Integer> stock = new HashMap<>();
        jdbc.query("SELECT store_code, product_code, current_stock FROM store_product",
                rs -> {
                    stock.put(rs.getString(1) + "-" + rs.getString(2), rs.getInt(3));
                });
        Map<String, int[]> fc = new HashMap<>();
        Map<String, boolean[]> present = new HashMap<>();
        jdbc.query("SELECT store_code, product_code, forecast_date, quantity FROM demand_forecast WHERE forecast_date BETWEEN ? AND ?",
                rs -> {
                    String k = rs.getString(1) + "-" + rs.getString(2);
                    int d = (int) (rs.getDate(3).toLocalDate().toEpochDay() - calcDate.toEpochDay());
                    fc.computeIfAbsent(k, x -> new int[30])[d] = rs.getInt(4);
                    present.computeIfAbsent(k, x -> new boolean[30])[d] = true;
                }, Date.valueOf(calcDate), Date.valueOf(calcDate.plusDays(29)));
        List<CalcMessages.Item> items = new ArrayList<>();
        for (Map.Entry<String, ParamValues> e : new TreeMap<>(params).entrySet()) {
            String k = e.getKey();
            Integer st = stock.get(k);
            if (st == null) {
                continue;
            }
            ParamValues p = e.getValue();
            boolean[] has = present.get(k);
            int sum = 0;
            for (int d = 0; d < p.cycleDays(); d++) {
                if (has == null || !has[d]) {
                    throw new MissingForecastException(k);
                }
                sum += fc.get(k)[d];
            }
            Calculator.Outcome o = Calculator.calculate(p, st, sum);
            int dash = k.indexOf('-');
            items.add(new CalcMessages.Item(k.substring(0, dash), k.substring(dash + 1), st, calcDate.toString(),
                    calcDate.plusDays(p.cycleDays() - 1L).toString(), sum, o.avgDailyDemand().toPlainString(), p.safetyDays(),
                    p.cycleDays(), p.moq(), o.suggestedStock(), o.suggestedQty(), o.moqApplied()));
        }
        return new CalcMessages.Result(batchId, batchNo, versionNo, "SUCCEEDED", null, items);
    }
}

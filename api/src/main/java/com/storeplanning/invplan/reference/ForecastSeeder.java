package com.storeplanning.invplan.reference;

import com.storeplanning.invplan.config.AppProperties;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 预置需求预测：为全部门店商品补齐 [今天, 今天+59] 中缺少的日期（已有的不改写）。 */
@Component
public class ForecastSeeder implements ApplicationRunner {
    public static final int HORIZON_DAYS = 60;
    private static final Logger log = LoggerFactory.getLogger(ForecastSeeder.class);
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final AppProperties props;

    public ForecastSeeder(JdbcTemplate jdbc, Clock clock, AppProperties props) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        ensure(today());
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(props.zone()));
    }

    public void ensure(LocalDate from) {
        LocalDate to = from.plusDays(HORIZON_DAYS - 1L);
        Long spCount = jdbc.queryForObject("SELECT COUNT(*) FROM store_product", Long.class);
        Long have = jdbc.queryForObject(
                "SELECT COUNT(*) FROM demand_forecast WHERE forecast_date BETWEEN ? AND ?", Long.class,
                Date.valueOf(from), Date.valueOf(to));
        long expected = (spCount == null ? 0 : spCount) * HORIZON_DAYS;
        if (have != null && have >= expected) {
            return;
        }
        List<String[]> sps = jdbc.query("SELECT store_code, product_code FROM store_product",
                (rs, i) -> new String[] {rs.getString(1), rs.getString(2)});
        List<Object[]> rows = new ArrayList<>();
        for (String[] sp : sps) {
            int s = PresetDataFormula.storeIndex(sp[0]);
            int p = PresetDataFormula.productIndex(sp[1]);
            for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
                int qty = (s < 0 || p < 0) ? 10 : PresetDataFormula.forecast(s, p, d);
                rows.add(new Object[] {sp[0], sp[1], Date.valueOf(d), qty});
            }
        }
        jdbc.batchUpdate("INSERT IGNORE INTO demand_forecast (store_code, product_code, forecast_date, quantity) VALUES (?, ?, ?, ?)", rows);
        log.info("需求预测已补齐：{} 至 {}", from, to);
    }
}

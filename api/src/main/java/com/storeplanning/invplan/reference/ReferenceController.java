package com.storeplanning.invplan.reference;

import com.storeplanning.invplan.common.AllowedQuery;
import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.QueryParams;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReferenceController {
    private final JdbcTemplate jdbc;

    public ReferenceController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record StoreDto(String code, String name) {
    }

    public record ForecastDay(String date, int quantity) {
    }

    public record Inputs(String storeCode, String productCode, int currentStock, List<ForecastDay> forecast) {
    }

    @GetMapping("/api/stores")
    public List<StoreDto> stores() {
        return jdbc.query("SELECT code, name FROM store ORDER BY code", (rs, i) -> new StoreDto(rs.getString(1), rs.getString(2)));
    }

    @GetMapping("/api/store-products/{storeCode}/{productCode}/inputs")
    @AllowedQuery({"from", "days"})
    public Inputs inputs(@PathVariable String storeCode, @PathVariable String productCode, HttpServletRequest request) {
        QueryParams q = QueryParams.of(request);
        String fromText = q.requireString("from", 10);
        LocalDate from;
        try {
            from = LocalDate.parse(fromText);
        } catch (DateTimeParseException e) {
            throw ApiException.badQuery("from", "必须是 YYYY-MM-DD 格式的日期");
        }
        if (!q.has("days")) {
            throw ApiException.badQuery("days", "必须提供");
        }
        int days = q.optInt("days", 1, 60, 1, " 1～60 的整数");
        List<Map<String, Object>> sp = jdbc.queryForList(
                "SELECT current_stock FROM store_product WHERE store_code = ? AND product_code = ?", storeCode, productCode);
        if (sp.isEmpty()) {
            throw ApiException.notFound("STORE_PRODUCT_NOT_FOUND", "门店商品不存在");
        }
        int stock = ((Number) sp.get(0).get("current_stock")).intValue();
        List<ForecastDay> fc = jdbc.query(
                "SELECT forecast_date, quantity FROM demand_forecast WHERE store_code = ? AND product_code = ?"
                        + " AND forecast_date BETWEEN ? AND ? ORDER BY forecast_date",
                (rs, i) -> new ForecastDay(rs.getDate(1).toLocalDate().toString(), rs.getInt(2)),
                storeCode, productCode, Date.valueOf(from), Date.valueOf(from.plusDays(days - 1L)));
        return new Inputs(storeCode, productCode, stock, fc);
    }
}

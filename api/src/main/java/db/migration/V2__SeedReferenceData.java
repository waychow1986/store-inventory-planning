package db.migration;

import com.storeplanning.invplan.reference.PresetDataFormula;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** 预置数据：门店、商品、门店商品与当前库存、296 条参数（版本 v1，来源“系统预置”）。需求预测由 ForecastSeeder 滚动补齐。 */
public class V2__SeedReferenceData extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection c = context.getConnection();
        Timestamp now = Timestamp.from(Instant.now());
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO store (code, name) VALUES (?, ?)")) {
            for (PresetDataFormula.Item s : PresetDataFormula.STORES) {
                ps.setString(1, s.code());
                ps.setString(2, s.name());
                ps.addBatch();
            }
            ps.executeBatch();
        }
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO product (code, name) VALUES (?, ?)")) {
            for (PresetDataFormula.Item p : PresetDataFormula.PRODUCTS) {
                ps.setString(1, p.code());
                ps.setString(2, p.name());
                ps.addBatch();
            }
            ps.executeBatch();
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO param_version (version_no, created_at, created_by_id, created_by_name, source_type, source_summary)"
                        + " VALUES (1, ?, NULL, '系统预置', 'SEED', '预置参数')")) {
            ps.setTimestamp(1, now);
            ps.executeUpdate();
        }
        try (PreparedStatement sp = c.prepareStatement(
                "INSERT INTO store_product (store_code, product_code, current_stock) VALUES (?, ?, ?)");
             PreparedStatement pc = c.prepareStatement(
                "INSERT INTO param_current (store_code, product_code, safety_days, cycle_days, moq, last_version_no,"
                        + " updated_by_name, updated_at) VALUES (?, ?, ?, ?, ?, 1, NULL, NULL)");
             PreparedStatement pr = c.prepareStatement(
                "INSERT INTO param_revision (store_code, product_code, version_no, safety_days, cycle_days, moq,"
                        + " changed_by_id, changed_by_name, changed_at, source_type) VALUES (?, ?, 1, ?, ?, ?, NULL, '系统预置', ?, 'SEED')")) {
            for (int s = 0; s < PresetDataFormula.STORES.size(); s++) {
                for (int p = 0; p < PresetDataFormula.PRODUCTS.size(); p++) {
                    String sc = PresetDataFormula.STORES.get(s).code();
                    String pcode = PresetDataFormula.PRODUCTS.get(p).code();
                    sp.setString(1, sc);
                    sp.setString(2, pcode);
                    sp.setInt(3, PresetDataFormula.currentStock(s, p));
                    sp.addBatch();
                    if (PresetDataFormula.hasParam(s, p)) {
                        int sd = PresetDataFormula.safetyDays(s, p);
                        int cd = PresetDataFormula.cycleDays(s, p);
                        int mq = PresetDataFormula.moq(s, p);
                        pc.setString(1, sc);
                        pc.setString(2, pcode);
                        pc.setInt(3, sd);
                        pc.setInt(4, cd);
                        pc.setInt(5, mq);
                        pc.addBatch();
                        pr.setString(1, sc);
                        pr.setString(2, pcode);
                        pr.setInt(3, sd);
                        pr.setInt(4, cd);
                        pr.setInt(5, mq);
                        pr.setTimestamp(6, now);
                        pr.addBatch();
                    }
                }
            }
            sp.executeBatch();
            pc.executeBatch();
            pr.executeBatch();
        }
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO param_head (id, current_version) VALUES (1, 1)")) {
            ps.executeUpdate();
        }
    }
}

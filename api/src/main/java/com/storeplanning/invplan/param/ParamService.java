package com.storeplanning.invplan.param;

import com.fasterxml.jackson.databind.JsonNode;
import com.storeplanning.invplan.auth.CurrentPlanner;
import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.FieldError;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class ParamService {
    private final ParamRepository repo;
    private final ParamVersionService versions;
    private final Clock clock;

    public ParamService(ParamRepository repo, ParamVersionService versions, Clock clock) {
        this.repo = repo;
        this.versions = versions;
        this.clock = clock;
    }

    /** 校验请求体中的三项参数（JSON 值原样校验）；全部错误一次返回。 */
    public static ParamValues validate(JsonNode body) {
        List<FieldError> errors = new ArrayList<>();
        Integer[] values = new Integer[3];
        ParamRules.Field[] fields = ParamRules.Field.values();
        for (int i = 0; i < fields.length; i++) {
            ParamRules.Field f = fields[i];
            JsonNode n = body == null ? null : body.get(f.key);
            ParamRules.Check c;
            if (n == null || n.isNull() || (n.isTextual() && n.asText().trim().isEmpty())) {
                c = new ParamRules.Check(null, "REQUIRED", "不能为空");
            } else if (n.isNumber()) {
                c = checkJsonNumber(f, n);
            } else {
                c = new ParamRules.Check(null, "NOT_INTEGER", "必须是整数");
            }
            if (c.ok()) {
                values[i] = c.value();
            } else {
                String msg = "REQUIRED".equals(c.code()) ? f.label + "不能为空" : ParamRules.fieldMessage(f, c);
                errors.add(new FieldError(f.key, c.code(), msg));
            }
        }
        if (!errors.isEmpty()) {
            throw ApiException.validation("保存不成功，请修改标红的字段。参数保持原值。", errors);
        }
        return new ParamValues(values[0], values[1], values[2]);
    }

    /** JSON 数字：应用的 Jackson 按 BigDecimal 读小数（不丢精度）；仍读成无穷大或无法换算时按“不是整数”。 */
    private static ParamRules.Check checkJsonNumber(ParamRules.Field f, JsonNode n) {
        try {
            return ParamRules.checkNumber(f, n.decimalValue());
        } catch (NumberFormatException | ArithmeticException e) {
            return new ParamRules.Check(null, "NOT_INTEGER", "必须是整数");
        }
    }

    /** 一项要写入的修订：before 为写入前的现值（缺少参数为 null）。 */
    public record Change(String storeCode, String productCode, Integer rowNo, ParamValues before, ParamValues after) {
    }

    /**
     * 在已持有版本头写锁的事务内，按现有规则写入修订、现值与一个新版本（单条保存与导入共用，规则同原单条保存与导入生效）：
     * 单条来源 SINGLE；导入来源 IMPORT + 导入编号 + 文件名 + 行号。返回新版本号。
     */
    public int applyChanges(int versionBefore, List<Change> changes, CurrentPlanner planner, String sourceType, Long importId,
                            String importFileName, String summary, Instant now) {
        int after = versionBefore + 1;
        List<ParamRepository.Revision> revisions = changes.stream().map(c -> new ParamRepository.Revision(c.storeCode(), c.productCode(),
                after, c.after(), c.before(), planner.id(), planner.displayName(), now, sourceType, importId, importFileName,
                "IMPORT".equals(sourceType) ? c.rowNo() : null)).toList();
        repo.insertRevisions(revisions);
        for (Change c : changes) {
            repo.upsertCurrent(c.storeCode(), c.productCode(), c.after(), after, planner.displayName(), now);
        }
        versions.createVersion(after, planner, sourceType, importId, summary, now);
        return after;
    }

    /** 单条保存的版本来源摘要（与原单条保存相同）。 */
    public static String singleSummary(String storeCode, String storeName, String productCode, String productName) {
        return storeCode + " " + storeName + " / " + productCode + " " + productName;
    }

    public Clock clock() {
        return clock;
    }

    /** 读一个门店商品的现值（不加锁）。 */
    public Optional<ParamValues> current(String storeCode, String productCode) {
        return repo.current(storeCode, productCode);
    }
}

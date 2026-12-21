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
import org.springframework.transaction.annotation.Transactional;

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

    public record SaveResult(boolean changed, int versionBefore, int versionAfter, ParamItem item) {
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

    @Transactional
    public SaveResult save(String storeCode, String productCode, JsonNode body, CurrentPlanner planner) {
        ParamItem existing = repo.find(storeCode, productCode)
                .orElseThrow(() -> ApiException.notFound("STORE_PRODUCT_NOT_FOUND", "门店商品不存在"));
        ParamValues v = validate(body);
        int before = versions.lockForWrite();
        Optional<ParamValues> cur = repo.currentForUpdate(storeCode, productCode);
        if (cur.isPresent() && cur.get().equals(v)) {
            return new SaveResult(false, before, before, repo.find(storeCode, productCode).orElseThrow());
        }
        int after = before + 1;
        Instant now = clock.instant();
        repo.insertRevisions(List.of(new ParamRepository.Revision(storeCode, productCode, after, v, cur.orElse(null),
                planner.id(), planner.displayName(), now, "SINGLE", null, null, null)));
        repo.upsertCurrent(storeCode, productCode, v, after, planner.displayName(), now);
        versions.createVersion(after, planner, "SINGLE", null,
                existing.storeCode() + " " + existing.storeName() + " / " + existing.productCode() + " " + existing.productName(), now);
        return new SaveResult(true, before, after, repo.find(storeCode, productCode).orElseThrow());
    }
}

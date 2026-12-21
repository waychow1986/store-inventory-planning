package com.storeplanning.invplan.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.storeplanning.invplan.auth.SessionKeys;
import com.storeplanning.invplan.auth.TokenCompare;
import com.storeplanning.invplan.batch.BatchMapper;
import com.storeplanning.invplan.batch.BatchRepository;
import com.storeplanning.invplan.batch.BatchRow;
import com.storeplanning.invplan.calc.CalcHold;
import com.storeplanning.invplan.calc.CalcService;
import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.FieldError;
import com.storeplanning.invplan.common.PlannerTestSwitch;
import com.storeplanning.invplan.config.AppProperties;
import com.storeplanning.invplan.impact.EstimateTestSwitches;
import com.storeplanning.invplan.messaging.CalcMessages;
import com.storeplanning.invplan.messaging.CalcPublisher;
import com.storeplanning.invplan.param.ParamRepository;
import com.storeplanning.invplan.param.ParamValues;
import com.storeplanning.invplan.param.ParamVersionService;
import com.storeplanning.invplan.schedule.PowerJobRegistrar;
import com.storeplanning.invplan.schedule.ScheduleService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * 只在测试环境开放的造数入口（计划 3.9、7.3）：请求头 X-Test-Support-Token 须等于注入的 TEST_SUPPORT_TOKEN；
 * 没有注入该值时（模拟运行环境与正式环境）整个路径返回 404。
 */
@RestController
public class TestSupportController {
    private static final Logger log = LoggerFactory.getLogger(TestSupportController.class);
    private static final String HEADER = "X-Test-Support-Token";
    private final AppProperties props;
    private final PowerJobRegistrar registrar;
    private final CalcHold hold;
    private final BatchRepository batches;
    private final BatchMapper mapper;
    private final CalcService calc;
    private final CalcPublisher publisher;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ParamVersionService versions;
    private final ParamRepository params;
    private final TransactionTemplate tx;
    private final SessionRepository<Session> sessions;
    private final ScheduleService schedule;
    private final EstimateTestSwitches estimateSwitches;

    @SuppressWarnings("unchecked")
    public TestSupportController(AppProperties props, PowerJobRegistrar registrar, CalcHold hold, BatchRepository batches, BatchMapper mapper,
                                 CalcService calc, CalcPublisher publisher, JdbcTemplate jdbc, Clock clock, ParamVersionService versions,
                                 ParamRepository params, TransactionTemplate tx, SessionRepository<? extends Session> sessions,
                                 ScheduleService schedule, EstimateTestSwitches estimateSwitches) {
        this.schedule = schedule;
        this.estimateSwitches = estimateSwitches;
        this.props = props;
        this.registrar = registrar;
        this.hold = hold;
        this.batches = batches;
        this.mapper = mapper;
        this.calc = calc;
        this.publisher = publisher;
        this.jdbc = jdbc;
        this.clock = clock;
        this.versions = versions;
        this.params = params;
        this.tx = tx;
        this.sessions = (SessionRepository<Session>) sessions;
    }

    private void guard(String token) {
        if (!props.testSupportEnabled()) {
            throw ApiException.notFound("NOT_FOUND", "请求的内容不存在");
        }
        if (!TokenCompare.matches(token, props.testSupportToken())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "TEST_SUPPORT_TOKEN_INVALID", "测试造数令牌不正确");
        }
    }

    private BatchRow batch(String batchNo) {
        return batches.findByNo(batchNo).orElseThrow(() -> ApiException.notFound("BATCH_NOT_FOUND", "批次不存在"));
    }

    @PostMapping("/api/test-support/scheduled-trigger")
    public ResponseEntity<Map<String, Object>> scheduledTrigger(@RequestHeader(value = HEADER, required = false) String token) {
        guard(token);
        long instance = registrar.runNow();
        log.info("测试入口：经 PowerJob 立即运行定时任务，实例 {}", instance);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("powerJobInstanceId", instance));
    }

    /** 暂停开关的状态，以及正在被它挡住的批次号（遵守开关的计算消费者登记）。 */
    @GetMapping("/api/test-support/calc-hold")
    public Map<String, Object> calcHoldState(@RequestHeader(value = HEADER, required = false) String token) {
        guard(token);
        return Map.of("held", hold.held(), "heldBatchNos", List.copyOf(hold.heldBatchNos()));
    }

    @PutMapping("/api/test-support/calc-hold")
    public Map<String, Object> calcHold(@RequestHeader(value = HEADER, required = false) String token, @RequestBody JsonNode body) {
        guard(token);
        boolean held = body != null && body.path("held").asBoolean(false);
        hold.set(held);
        return Map.of("held", held);
    }

    @PostMapping("/api/test-support/batches/{batchNo}/age")
    public Object age(@RequestHeader(value = HEADER, required = false) String token, @PathVariable String batchNo, @RequestBody JsonNode body) {
        guard(token);
        int minutes = body == null ? 0 : body.path("minutes").asInt(0);
        if (minutes < 1 || minutes > 1440) {
            throw ApiException.validation("minutes 需为 1～1440", List.of(new FieldError("minutes", "OUT_OF_RANGE", "minutes 需为 1～1440")));
        }
        BatchRow b = batch(batchNo);
        batches.setStartedAt(b.id(), b.startedAt().minus(Duration.ofMinutes(minutes)));
        return mapper.toDto(batch(batchNo));
    }

    @PostMapping("/api/test-support/batches/{batchNo}/redeliver-result")
    public ResponseEntity<Map<String, Object>> redeliver(@RequestHeader(value = HEADER, required = false) String token,
                                                         @PathVariable String batchNo) {
        guard(token);
        BatchRow b = batch(batchNo);
        if (b.paramVersionNo() == null || b.calcDate() == null) {
            throw ApiException.conflict("BATCH_NOT_CALCULATED", "该批次没有计算结果");
        }
        CalcMessages.Result r = calc.compute(b.id(), b.batchNo(), b.paramVersionNo(), b.calcDate());
        publisher.sendResult(r);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of());
    }

    @PostMapping("/api/test-support/exports/{exportId}/expire")
    public Map<String, Object> expireExport(@RequestHeader(value = HEADER, required = false) String token, @PathVariable String exportId) {
        guard(token);
        int n = jdbc.update("UPDATE export_file SET expires_at = ? WHERE id = ?", Timestamp.from(clock.instant().minusSeconds(1)), exportId);
        if (n == 0) {
            throw ApiException.notFound("EXPORT_NOT_FOUND", "下载链接不存在");
        }
        return Map.of();
    }

    @PostMapping("/api/test-support/session/expire")
    public Map<String, Object> expireSession(@RequestHeader(value = HEADER, required = false) String token, @RequestBody JsonNode body,
                                             HttpServletRequest request) {
        guard(token);
        String mode = body == null ? "" : body.path("mode").asText("");
        String id = sessionId(request).orElseThrow(() -> ApiException.validation("请求没有带会话 Cookie",
                List.of(new FieldError("SESSION", "REQUIRED", "请求没有带会话 Cookie"))));
        Session s = sessions.findById(id);
        if (s == null) {
            throw ApiException.notFound("SESSION_NOT_FOUND", "会话不存在");
        }
        switch (mode) {
            case "IDLE" -> {
                s.setAttribute(SessionKeys.LAST_ACTIVITY, clock.millis() - Duration.ofMinutes(props.sessionIdleMinutes() + 1L).toMillis());
                sessions.save(s);
            }
            case "PURGED" -> request.setAttribute(SessionPurgeFilter.ATTR, id);
            default -> throw ApiException.validation("mode 需为 IDLE 或 PURGED", List.of(new FieldError("mode", "INVALID", "mode 需为 IDLE 或 PURGED")));
        }
        return Map.of();
    }

    private static Optional<String> sessionId(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        for (Cookie c : cookies) {
            if (SessionKeys.COOKIE.equals(c.getName()) && c.getValue() != null && !c.getValue().isEmpty()) {
                try {
                    return Optional.of(new String(Base64.getDecoder().decode(c.getValue()), StandardCharsets.UTF_8));
                } catch (IllegalArgumentException e) {
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }

    /** 按登录名设置或解除一个测试开关（计划 3.9）；loginName 须为已有账号。 */
    private ResponseEntity<Void> plannerSwitch(String token, JsonNode body, String flag, PlannerTestSwitch sw) {
        guard(token);
        JsonNode login = body == null ? null : body.get("loginName");
        if (login == null || !login.isTextual() || login.asText().isBlank()) {
            throw ApiException.validation("loginName 不能为空", List.of(new FieldError("loginName", "REQUIRED", "loginName 不能为空")));
        }
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM planner WHERE login_name = ?", Integer.class, login.asText());
        if (n == null || n == 0) {
            throw ApiException.validation("账号不存在", List.of(new FieldError("loginName", "INVALID", "账号不存在")));
        }
        JsonNode f = body.get(flag);
        if (f == null || !f.isBoolean()) {
            throw ApiException.validation(flag + " 须为 true 或 false", List.of(new FieldError(flag, "INVALID", flag + " 须为 true 或 false")));
        }
        sw.set(login.asText(), f.booleanValue());
        log.info("测试入口：开关 {} 已{}", flag, f.booleanValue() ? "设置" : "解除");
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/api/test-support/schedule-unavailable")
    public ResponseEntity<Void> scheduleUnavailable(@RequestHeader(value = HEADER, required = false) String token,
                                                    @RequestBody(required = false) JsonNode body) {
        return plannerSwitch(token, body, "unavailable", schedule.unavailableSwitch());
    }

    @PutMapping("/api/test-support/impact-estimate-failure")
    public ResponseEntity<Void> impactEstimateFailure(@RequestHeader(value = HEADER, required = false) String token,
                                                      @RequestBody(required = false) JsonNode body) {
        return plannerSwitch(token, body, "failing", estimateSwitches.failure());
    }

    @PutMapping("/api/test-support/no-successful-batch")
    public ResponseEntity<Void> noSuccessfulBatch(@RequestHeader(value = HEADER, required = false) String token,
                                                  @RequestBody(required = false) JsonNode body) {
        return plannerSwitch(token, body, "enabled", estimateSwitches.noSuccessfulBatch());
    }

    @PostMapping("/api/test-support/store-products/{storeCode}/{productCode}/clear-parameter")
    public Map<String, Object> clearParameter(@RequestHeader(value = HEADER, required = false) String token, @PathVariable String storeCode,
                                              @PathVariable String productCode) {
        guard(token);
        if (params.find(storeCode, productCode).isEmpty()) {
            throw ApiException.notFound("STORE_PRODUCT_NOT_FOUND", "门店商品不存在");
        }
        Integer after = tx.execute(s -> {
            int before = versions.lockForWrite();
            Optional<ParamValues> cur = params.currentForUpdate(storeCode, productCode);
            if (cur.isEmpty()) {
                return before;
            }
            int next = before + 1;
            Instant now = clock.instant();
            params.insertRevisions(List.of(new ParamRepository.Revision(storeCode, productCode, next, null, cur.get(), null, "测试造数", now,
                    "TEST_RESET", null, null, null)));
            params.deleteCurrent(storeCode, productCode);
            versions.createVersion(next, null, "TEST_RESET", null, "测试恢复为缺少参数：" + storeCode + "-" + productCode, now);
            return next;
        });
        return Map.of("versionAfter", after == null ? 0 : after);
    }
}

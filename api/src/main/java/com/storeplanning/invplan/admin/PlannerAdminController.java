package com.storeplanning.invplan.admin;

import com.storeplanning.invplan.auth.PlannerRepository;
import com.storeplanning.invplan.auth.TokenCompare;
import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.common.FieldError;
import com.storeplanning.invplan.config.AppProperties;
import jakarta.annotation.PostConstruct;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** 管理员预置计划员账号：PUT /api/admin/planners/{loginName}（Bearer ADMIN_API_TOKEN）。 */
@RestController
public class PlannerAdminController {
    private static final Logger log = LoggerFactory.getLogger(PlannerAdminController.class);
    private static final Pattern LOGIN = Pattern.compile("^[a-z0-9][a-z0-9._-]{2,31}$");
    static final int MIN_TOKEN_LENGTH = 32;
    private final AppProperties props;
    private final PlannerRepository planners;
    private final PasswordEncoder encoder;
    private final Clock clock;
    private boolean enabled;

    public PlannerAdminController(AppProperties props, PlannerRepository planners, PasswordEncoder encoder, Clock clock) {
        this.props = props;
        this.planners = planners;
        this.encoder = encoder;
        this.clock = clock;
    }

    @PostConstruct
    void init() {
        String t = props.adminToken();
        enabled = t != null && t.length() >= MIN_TOKEN_LENGTH;
        if (t != null && !t.isEmpty() && !enabled) {
            log.warn("管理员令牌短于 {} 个字符，账号预置接口未启用", MIN_TOKEN_LENGTH);
        }
    }

    public record PlannerRequest(String displayName, String password) {
    }

    public record PlannerResponse(String loginName, String displayName, boolean created) {
    }

    @PutMapping("/api/admin/planners/{loginName}")
    public PlannerResponse upsert(@PathVariable String loginName,
                                  @RequestHeader(value = "Authorization", required = false) String authorization,
                                  @RequestBody(required = false) PlannerRequest body) {
        if (!enabled) {
            throw ApiException.notFound("NOT_FOUND", "请求的内容不存在");
        }
        String provided = authorization != null && authorization.startsWith("Bearer ") ? authorization.substring(7) : "";
        if (!TokenCompare.matches(provided, props.adminToken())) {
            log.warn("管理员令牌不正确");
            throw new ApiException(HttpStatus.UNAUTHORIZED, "ADMIN_TOKEN_INVALID", "管理员令牌不正确");
        }
        List<FieldError> errors = new ArrayList<>();
        if (!LOGIN.matcher(loginName).matches()) {
            errors.add(new FieldError("loginName", "INVALID", "账号只能由小写字母、数字和 . _ - 组成，3～32 个字符"));
        }
        String dn = body == null || body.displayName() == null ? "" : body.displayName().trim();
        if (dn.isEmpty() || dn.length() > 32) {
            errors.add(new FieldError("displayName", "INVALID", "显示名需为 1～32 个字符"));
        }
        String pw = body == null || body.password() == null ? "" : body.password();
        if (pw.length() < 8 || pw.length() > 128) {
            errors.add(new FieldError("password", "INVALID", "口令需为 8～128 个字符"));
        }
        if (!errors.isEmpty()) {
            throw ApiException.validation("账号信息不合要求", errors);
        }
        boolean created = planners.upsert(loginName, dn, encoder.encode(pw), clock.instant());
        log.info("计划员账号已{}：{}", created ? "创建" : "更新", loginName);
        return new PlannerResponse(loginName, dn, created);
    }
}

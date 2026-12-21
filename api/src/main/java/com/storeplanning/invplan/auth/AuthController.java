package com.storeplanning.invplan.auth;

import com.storeplanning.invplan.common.ApiException;
import com.storeplanning.invplan.param.ParamVersionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.time.Clock;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {
    /** 账号不存在时也做一次 BCrypt 比较，避免以耗时区分账号是否存在。 */
    private final String dummyHash;
    private final PlannerRepository planners;
    private final PasswordEncoder encoder;
    private final Clock clock;
    private final ParamVersionService versions;

    public AuthController(PlannerRepository planners, PasswordEncoder encoder, Clock clock, ParamVersionService versions) {
        this.planners = planners;
        this.encoder = encoder;
        this.clock = clock;
        this.versions = versions;
        this.dummyHash = encoder.encode(java.util.UUID.randomUUID().toString());
    }

    public record LoginRequest(String loginName, String password) {
    }

    public record LoginResponse(String loginName, String displayName) {
    }

    public record Me(String loginName, String displayName, String role, int currentParamVersion) {
    }

    @GetMapping("/api/auth/csrf")
    public ResponseEntity<Void> csrf(CsrfToken token) {
        token.getToken();
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/auth/login")
    public LoginResponse login(@RequestBody(required = false) LoginRequest body, HttpServletRequest request) {
        String login = body == null || body.loginName() == null ? "" : body.loginName().trim();
        String password = body == null || body.password() == null ? "" : body.password();
        if (login.isEmpty() || password.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CREDENTIALS_REQUIRED", "请输入账号和密码");
        }
        Optional<PlannerRepository.PlannerRow> row = login.length() > 32 ? Optional.empty() : planners.findByLogin(login);
        boolean ok = encoder.matches(password, row.map(PlannerRepository.PlannerRow::passwordHash).orElse(dummyHash));
        if (row.isEmpty() || !ok) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "账号或密码错误，请重新输入");
        }
        PlannerRepository.PlannerRow p = row.get();
        HttpSession existing = request.getSession(false);
        if (existing != null) {
            existing.invalidate();
        }
        HttpSession session = request.getSession(true);
        session.setAttribute(SessionKeys.PLANNER, new CurrentPlanner(p.id(), p.loginName(), p.displayName()));
        session.setAttribute(SessionKeys.LAST_ACTIVITY, clock.millis());
        return new LoginResponse(p.loginName(), p.displayName());
    }

    @PostMapping("/api/auth/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/auth/me")
    public Me me(CurrentPlanner planner) {
        return new Me(planner.loginName(), planner.displayName(), "PLANNER", versions.currentVersion());
    }
}

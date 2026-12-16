package io.github.alwaysbeginner.aiservicekit.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class LoginController {

    private final LoginGuard guard;

    public LoginController(LoginGuard guard) {
        this.guard = guard;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest body,
                                                     HttpServletRequest request) {
        LoginGuard.Decision decision = guard.check(body.username(), clientIp(request));

        if (!decision.allowed()) {
            RateLimitDecision blocking = decision.blocking();
            return ResponseEntity.status(429)
                    .headers(headers -> {
                        headers.set("Retry-After", String.valueOf(blocking.retryAfterSeconds()));
                        headers.set("X-RateLimit-Limit", String.valueOf(blocking.limit()));
                        headers.set("X-RateLimit-Remaining", "0");
                    })
                    .body(Map.of(
                            "code", "RATE_LIMITED",
                            "rejectedBy", decision.rejectedBy(),
                            "retryAfterSeconds", blocking.retryAfterSeconds(),
                            "message", "尝试次数过多，请稍后再试"));
        }

        // 仅 demo：真实接口在这里校验密码，并在登录成功后重置那个真正重要的计数器。
        return ResponseEntity.ok(Map.of(
                "code", "OK",
                "username", body.username(),
                "steps", decision.steps().size()));
    }

    /**
     * 取客户端 IP。{@code X-Forwarded-For} 只取第一段——它是一串「客户端, 代理1, 代理2」，
     * 第一段才是原始来源。
     */
    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma < 0 ? forwarded : forwarded.substring(0, comma)).trim();
        }
        return request.getRemoteAddr();
    }

    public record LoginRequest(String username, String password) {
    }
}

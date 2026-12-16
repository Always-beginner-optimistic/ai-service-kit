package io.github.alwaysbeginner.aiservicekit.ratelimit;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Applies the two-dimension rule used on the login endpoint.
 *
 * <p>Checking the account first matters: a credential-stuffing run rotates
 * client IPs freely, so an IP-only limit is easy to sidestep, while a
 * per-account limit burns the attacker's budget for the account they actually
 * care about. The IP dimension stays as a cheap backstop against one host
 * hammering many accounts.</p>
 *
 * <p>Both checks happen before the password lookup, so a saturated limiter
 * never touches the database.</p>
 */
@Component
public class LoginGuard {

    static final RateLimitProperties.Rule ACCOUNT_RULE =
            new RateLimitProperties.Rule(10, java.time.Duration.ofMinutes(1));
    static final RateLimitProperties.Rule IP_RULE =
            new RateLimitProperties.Rule(30, java.time.Duration.ofMinutes(1));

    private final RateLimiter limiter;

    public LoginGuard(RateLimiter limiter) {
        this.limiter = limiter;
    }

    /**
     * @return every decision in the order it was evaluated; an empty list has
     *         already been collapsed into a single allow decision
     */
    public Decision check(String account, String clientIp) {
        RateLimitDecision byAccount = limiter.tryAcquire("login-account", account, ACCOUNT_RULE);
        if (!byAccount.allowed()) {
            return new Decision(false, "account", List.of(byAccount));
        }

        RateLimitDecision byIp = limiter.tryAcquire("login-ip", clientIp, IP_RULE);
        if (!byIp.allowed()) {
            return new Decision(false, "ip", List.of(byAccount, byIp));
        }

        return new Decision(true, "ok", List.of(byAccount, byIp));
    }

    public record Decision(boolean allowed, String rejectedBy, List<RateLimitDecision> steps) {
        public RateLimitDecision blocking() {
            return steps.get(steps.size() - 1);
        }
    }
}

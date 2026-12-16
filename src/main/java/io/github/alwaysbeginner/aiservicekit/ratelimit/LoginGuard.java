package io.github.alwaysbeginner.aiservicekit.ratelimit;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 登录接口上的双维度限流规则。
 *
 * <p>先查账号是有原因的：撞库的时候换 IP 是免费的，只做 IP 限流形同虚设；而按账号
 * 限流消耗的是攻击者真正想要的那个账号的额度。IP 维度留着兜底，防的是单台机器拿
 * 大量账号来撞。</p>
 *
 * <p>两个检查都在**密码校验之前**，也就是查库之前：限流器已经拦住了还去查数据库，
 * 那限流就失去了意义。</p>
 *
 * <p>顺序是硬编码的，不做成配置。反过来的话，被 IP 限流拦下的请求就不会去消耗账号
 * 额度了，换个 IP 就能绕过。</p>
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
     * @return 按评估顺序排列的每一步决策；放行时就是两步都是 allow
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
        /** 真正拦下这次请求的那一步。 */
        public RateLimitDecision blocking() {
            return steps.get(steps.size() - 1);
        }
    }
}

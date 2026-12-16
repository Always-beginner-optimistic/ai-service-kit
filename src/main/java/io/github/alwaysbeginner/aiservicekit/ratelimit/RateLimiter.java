package io.github.alwaysbeginner.aiservicekit.ratelimit;

/**
 * 按 {@code (规则名, 主体)} 计数的限流器。
 * 状态放在 Redis、放在内存、还是后端挂掉时干脆不放，由实现决定。
 */
public interface RateLimiter {

    /**
     * 消耗一次命中。
     *
     * @param ruleName 要应用的规则名，例如 {@code login-account}
     * @param subject  被限流的对象，例如账号或客户端 IP
     * @param rule     没有配置覆盖时使用的上限和窗口
     */
    RateLimitDecision tryAcquire(String ruleName, String subject, RateLimitProperties.Rule rule);
}

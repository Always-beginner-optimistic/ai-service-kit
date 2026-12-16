package io.github.alwaysbeginner.aiservicekit.ratelimit;

/**
 * A counter keyed by {@code (rule, subject)}. Implementations decide whether
 * the state lives in Redis, in memory, or nowhere when the backend is down.
 */
public interface RateLimiter {

    /**
     * Consume one hit.
     *
     * @param ruleName rule to apply, e.g. {@code login-account}
     * @param subject  who is being limited, e.g. the account or the client IP
     * @param rule     limit and window to use when no property overrides it
     */
    RateLimitDecision tryAcquire(String ruleName, String subject, RateLimitProperties.Rule rule);
}

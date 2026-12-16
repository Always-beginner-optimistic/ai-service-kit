package io.github.alwaysbeginner.aiservicekit.ratelimit;

/**
 * Result of one {@link RateLimiter#tryAcquire} call.
 *
 * @param allowed      whether the request may proceed
 * @param hit          hit count after this attempt, useful in logs and headers
 * @param limit        configured limit for this rule
 * @param retryAfterMs how long until the window resets
 */
public record RateLimitDecision(boolean allowed, long hit, int limit, long retryAfterMs) {

    public static RateLimitDecision allow(long hit, int limit, long retryAfterMs) {
        return new RateLimitDecision(true, hit, limit, retryAfterMs);
    }

    public static RateLimitDecision deny(long hit, int limit, long retryAfterMs) {
        return new RateLimitDecision(false, hit, limit, retryAfterMs);
    }

    public long remaining() {
        return Math.max(0L, limit - hit);
    }

    /** Seconds, rounded up: a 300ms wait should not turn into "retry twice now". */
    public long retryAfterSeconds() {
        return Math.max(1L, (retryAfterMs + 999L) / 1000L);
    }
}

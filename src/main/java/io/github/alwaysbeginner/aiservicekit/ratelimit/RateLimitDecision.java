package io.github.alwaysbeginner.aiservicekit.ratelimit;

/**
 * 一次 {@link RateLimiter#tryAcquire} 调用的结果。
 *
 * @param allowed      这次请求能不能放行
 * @param hit          本次尝试之后的命中数，写日志和响应头时有用
 * @param limit        这条规则的配置上限
 * @param retryAfterMs 距离窗口重置还有多久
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

    /** 秒数，向上取整：等 300ms 不该被说成「可以立刻重试两次」。 */
    public long retryAfterSeconds() {
        return Math.max(1L, (retryAfterMs + 999L) / 1000L);
    }
}

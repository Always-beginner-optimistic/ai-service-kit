package io.github.alwaysbeginner.aiservicekit.ratelimit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Wires the Redis limiter when Redis is configured, and a process-local one
 * when {@code demo.rate-limit.store=memory} — which is what tests and a laptop
 * without Docker use.
 */
@Configuration
public class RateLimitConfig {

    @Bean
    @ConditionalOnMissingBean(RateLimiter.class)
    @ConditionalOnProperty(name = "demo.rate-limit.store", havingValue = "redis", matchIfMissing = true)
    public RateLimiter redisRateLimiter(StringRedisTemplate redis, RateLimitProperties props) {
        return new RedisRateLimiter(redis, props);
    }

    @Bean
    @ConditionalOnMissingBean(RateLimiter.class)
    @ConditionalOnProperty(name = "demo.rate-limit.store", havingValue = "memory")
    public RateLimiter inMemoryRateLimiter() {
        return new InMemoryRateLimiter();
    }

    /**
     * Fixed-window counter in a map. A single increment is not the atomic
     * property that matters here; the window bookkeeping is.
     */
    public static final class InMemoryRateLimiter implements RateLimiter {

        private record Window(long startedAtNanos, AtomicLong hits) {
        }

        private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

        @Override
        public RateLimitDecision tryAcquire(String ruleName, String subject, RateLimitProperties.Rule rule) {
            long windowNanos = Duration.ofMillis(rule.window().toMillis()).toNanos();
            long now = System.nanoTime();

            Window window = windows.compute(ruleName + ":" + subject, (key, current) -> {
                if (current == null || now - current.startedAtNanos() >= windowNanos) {
                    return new Window(now, new AtomicLong(0));
                }
                return current;
            });

            long hits = window.hits().incrementAndGet();
            long elapsedNanos = now - window.startedAtNanos();
            long remainingMs = Math.max(0L, (windowNanos - elapsedNanos) / 1_000_000L);

            return hits > rule.limit()
                    ? RateLimitDecision.deny(hits, rule.limit(), remainingMs)
                    : RateLimitDecision.allow(hits, rule.limit(), remainingMs);
        }
    }
}

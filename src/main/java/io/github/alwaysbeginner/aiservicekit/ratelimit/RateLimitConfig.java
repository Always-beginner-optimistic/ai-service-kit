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
 * 配了 Redis 就用 Redis 实现；{@code demo.rate-limit.store=memory} 时用进程内实现
 * ——测试和没有 Docker 的笔记本走的是这条路。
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
     * Map 里的固定窗口计数器。单次自增的原子性不是重点，窗口的记账才是。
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

package io.github.alwaysbeginner.aiservicekit.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;

/**
 * Redis-backed limiter executing {@code lua/fixed_window.lua}.
 *
 * <p>Failure policy is the interesting part. A limiter is infrastructure; when
 * it is unreachable the choice is to fail open (let traffic through, protecting
 * availability) or closed (refuse everything, protecting the database). For a
 * login endpoint on a low-traffic product, locking every user out because Redis
 * hiccuped is the worse outcome, so this implementation fails open and logs at
 * warn level — loud enough to alert on, quiet enough not to spin.</p>
 */
public class RedisRateLimiter implements RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);

    private static final String KEY_PREFIX = "rl:";

    private final StringRedisTemplate redis;
    private final RateLimitProperties props;
    private final DefaultRedisScript<List> script;

    public RedisRateLimiter(StringRedisTemplate redis, RateLimitProperties props) {
        this.redis = redis;
        this.props = props;
        DefaultRedisScript<List> s = new DefaultRedisScript<>();
        s.setLocation(new ClassPathResource("lua/fixed_window.lua"));
        s.setResultType(List.class);
        this.script = s;
    }

    @Override
    public RateLimitDecision tryAcquire(String ruleName, String subject, RateLimitProperties.Rule rule) {
        RateLimitProperties.Rule effective = props.rule(ruleName, rule);
        String key = KEY_PREFIX + ruleName + ":" + subject;

        try {
            List<?> result = redis.execute(
                    script,
                    List.of(key),
                    String.valueOf(effective.limit()),
                    String.valueOf(effective.window().toMillis()));

            if (result == null || result.size() < 2) {
                // A script that returns nothing means the wire format changed;
                // treat it as an outage rather than as "allowed".
                return onBackendFailure(ruleName, subject, effective, "empty script reply");
            }

            long hits = ((Number) result.get(0)).longValue();
            long ttl = ((Number) result.get(1)).longValue();
            if (ttl < 0) {
                ttl = effective.window().toMillis();
            }

            return hits > effective.limit()
                    ? RateLimitDecision.deny(hits, effective.limit(), ttl)
                    : RateLimitDecision.allow(hits, effective.limit(), ttl);
        } catch (RuntimeException e) {
            return onBackendFailure(ruleName, subject, effective, e.getMessage());
        }
    }

    private RateLimitDecision onBackendFailure(String ruleName, String subject,
                                               RateLimitProperties.Rule rule, String reason) {
        if (props.failOpen()) {
            log.warn("rate limiter unavailable ({}), failing OPEN for rule={} subject={}",
                    reason, ruleName, subject);
            return RateLimitDecision.allow(0, rule.limit(), 0);
        }
        log.error("rate limiter unavailable ({}), failing CLOSED for rule={} subject={}",
                reason, ruleName, subject);
        return RateLimitDecision.deny(rule.limit() + 1, rule.limit(), 1_000L);
    }
}

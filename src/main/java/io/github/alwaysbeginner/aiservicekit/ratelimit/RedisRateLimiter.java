package io.github.alwaysbeginner.aiservicekit.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;

/**
 * 执行 {@code lua/fixed_window.lua} 的 Redis 限流器。
 *
 * <p>失败策略才是重点。限流器是基础设施；它不可达时要选一边：放行（保住可用性）
 * 或者拒绝（保住数据库）。对一个低并发产品的登录接口来说，因为 Redis 抖一下就让
 * 所有用户登不进去是更糟的结果，所以这里选放行，并用 warn 级别打日志——响到能告警，
 * 又不至于刷屏。</p>
 *
 * <p>注意 {@code failOpen} 的默认值是 false：安全相关的开关，默认应该保守，
 * 要放行必须显式配置。</p>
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
                // 脚本什么都没返回，说明线上格式变了；当成故障处理，而不是当成「放行」。
                return onBackendFailure(ruleName, subject, effective, "脚本返回为空");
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
            log.warn("限流器不可用 ({}), 规则={} 主体={}，选择放行", reason, ruleName, subject);
            return RateLimitDecision.allow(0, rule.limit(), 0);
        }
        log.error("限流器不可用 ({}), 规则={} 主体={}，选择拒绝", reason, ruleName, subject);
        return RateLimitDecision.deny(rule.limit() + 1, rule.limit(), 1_000L);
    }
}

package io.github.alwaysbeginner.aiservicekit.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.Map;

/**
 * {@code demo.rate-limit.rules.login-account=10/60s} 读作「每 60 秒 10 次」。
 * 规则按名字配置，所以新增一个接口只需要加一行配置，不用改代码。
 */
@ConfigurationProperties(prefix = "demo.rate-limit")
public record RateLimitProperties(
        @DefaultValue("false") boolean failOpen,
        @DefaultValue Map<String, String> rules
) {

    /**
     * 把 {@code "10/60s"} 解析成上限和窗口。
     */
    public Rule rule(String name, Rule fallback) {
        String spec = rules.get(name);
        if (spec == null || spec.isBlank()) {
            return fallback;
        }
        int slash = spec.indexOf('/');
        if (slash < 0) {
            throw new IllegalArgumentException("限流规则必须写成 10/60s 这样，实际是: " + spec);
        }
        int limit = Integer.parseInt(spec.substring(0, slash).trim());
        Duration window = parseDuration(spec.substring(slash + 1).trim());
        return new Rule(limit, window);
    }

    private static Duration parseDuration(String raw) {
        if (raw.endsWith("ms")) {
            return Duration.ofMillis(Long.parseLong(raw.substring(0, raw.length() - 2)));
        }
        if (raw.endsWith("s")) {
            return Duration.ofSeconds(Long.parseLong(raw.substring(0, raw.length() - 1)));
        }
        if (raw.endsWith("m")) {
            return Duration.ofMinutes(Long.parseLong(raw.substring(0, raw.length() - 1)));
        }
        throw new IllegalArgumentException("不支持的时间单位: " + raw);
    }

    public record Rule(int limit, Duration window) {
    }
}

package io.github.alwaysbeginner.aiservicekit.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.Map;

/**
 * {@code demo.rate-limit.rules.login-account=10/60s} reads as "10 hits per
 * 60 seconds". Rules are keyed by name so a new endpoint only needs a
 * property, not a code change.
 */
@ConfigurationProperties(prefix = "demo.rate-limit")
public record RateLimitProperties(
        @DefaultValue("false") boolean failOpen,
        @DefaultValue Map<String, String> rules
) {

    /**
     * Parses {@code "10/60s"} into a limit and a window.
     */
    public Rule rule(String name, Rule fallback) {
        String spec = rules.get(name);
        if (spec == null || spec.isBlank()) {
            return fallback;
        }
        int slash = spec.indexOf('/');
        if (slash < 0) {
            throw new IllegalArgumentException("rate-limit rule must look like 10/60s, got: " + spec);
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
        throw new IllegalArgumentException("unsupported duration suffix: " + raw);
    }

    public record Rule(int limit, Duration window) {
    }
}

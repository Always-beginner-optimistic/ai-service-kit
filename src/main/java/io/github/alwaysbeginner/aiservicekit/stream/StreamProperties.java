package io.github.alwaysbeginner.aiservicekit.stream;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Chunking rules for the streaming endpoint.
 *
 * <p>These are the numbers the original service settled on after tuning against
 * real model output: too many tiny SSE events waste bandwidth and make the
 * client re-render constantly, too few make the reply feel frozen.</p>
 *
 * @param flushChars     write a chunk once this many characters are buffered
 * @param flushIntervalMs wall-clock ceiling between two chunks
 * @param holdbackChars  characters kept back so a Markdown fence or an inline
 *                       code span is never split across two events
 * @param maxTokens      reply length cap for the canned token source
 * @param tokenDelayMs   simulated per-token latency
 */
@ConfigurationProperties(prefix = "demo.stream")
public record StreamProperties(
        @DefaultValue("128") int flushChars,
        @DefaultValue("80") long flushIntervalMs,
        @DefaultValue("12") int holdbackChars,
        @DefaultValue("200") int maxTokens,
        @DefaultValue("15") long tokenDelayMs
) {

    public StreamProperties {
        if (flushChars <= holdbackChars) {
            throw new IllegalArgumentException("flushChars must exceed holdbackChars, or no chunk could ever be sent");
        }
    }
}

package io.github.alwaysbeginner.aiservicekit.tag;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Thresholds for the three-way match. Two cutoffs, not one: a single number
 * either lets near-misses pollute the dictionary or forces a reviewer to wade
 * through obvious misses.
 *
 * @param autoMatchAt   at or above this, write the dictionary tag directly
 * @param reviewFrom    at or above this (but below autoMatchAt), queue for review
 */
@ConfigurationProperties(prefix = "demo.tag")
public record TagMatchProperties(
        @DefaultValue("0.79") double autoMatchAt,
        @DefaultValue("0.50") double reviewFrom
) {

    public TagMatchProperties {
        if (reviewFrom >= autoMatchAt) {
            throw new IllegalArgumentException("reviewFrom must be below autoMatchAt");
        }
    }
}

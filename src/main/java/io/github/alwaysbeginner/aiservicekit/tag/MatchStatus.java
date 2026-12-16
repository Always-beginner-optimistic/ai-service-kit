package io.github.alwaysbeginner.aiservicekit.tag;

import java.util.Locale;

/**
 * Outcome of resolving one suggestion against the dictionary.
 */
public enum MatchStatus {
    /** Hit the canonical name or an alias; safe to write as-is. */
    MATCHED,
    /** Close enough to be useful, not close enough to be trusted: queue it. */
    PENDING,
    /** New vocabulary; needs a human to either bless it or drop it. */
    NEW,
    /** The model cited evidence it was never given — a prompt-injection smell. */
    REJECTED;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}

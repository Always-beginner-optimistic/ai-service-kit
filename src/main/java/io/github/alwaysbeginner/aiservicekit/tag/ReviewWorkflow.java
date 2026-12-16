package io.github.alwaysbeginner.aiservicekit.tag;

import java.util.List;

/**
 * The review actions, written as a pure state transition so the rules are
 * testable without a database.
 *
 * <ul>
 *   <li><b>APPROVE</b> — the word becomes part of the dictionary, its use_count
 *       grows, and any pending suggestion that was waiting on it is re-run.</li>
 *   <li><b>REJECT</b> — only the pending row changes. The user's tag list is
 *       untouched: the model was wrong, the caregiver was not retagged.</li>
 *   <li><b>MERGE</b> — the source word is retired (soft delete), target tags are
 *       rewritten to the canonical name, and a correction row is written so the
 *       change is explainable later.</li>
 * </ul>
 */
public final class ReviewWorkflow {

    private ReviewWorkflow() {
    }

    public record PendingTag(long id, String name, MatchStatus status) {
    }

    public record Correction(long pendingId, String from, String to, ReviewAction action) {
    }

    /**
     * @return the follow-up that the caller should persist; empty for a reject,
     *         which writes nothing but the status column
     */
    public static ReviewOutcome apply(ReviewAction action, PendingTag pending, String canonicalName) {
        return switch (action) {
            case APPROVE -> new ReviewOutcome(
                    new PendingTag(pending.id(), canonicalName, MatchStatus.MATCHED),
                    List.of(),
                    List.of(new Correction(pending.id(), pending.name(), canonicalName, action)),
                    true);
            case REJECT -> new ReviewOutcome(
                    new PendingTag(pending.id(), pending.name(), MatchStatus.REJECTED),
                    List.of(),
                    List.of(),
                    false);
            case MERGE -> new ReviewOutcome(
                    new PendingTag(pending.id(), canonicalName, MatchStatus.MATCHED),
                    List.of(pending.name()),
                    List.of(new Correction(pending.id(), pending.name(), canonicalName, action)),
                    true);
        };
    }

    /**
     * @param updated        the row to write back
     * @param retireAliases  dictionary words to soft-delete
     * @param corrections    audit rows, one per touched tag
     * @param replayYours    whether pending suggestions should be re-evaluated
     */
    public record ReviewOutcome(
            PendingTag updated,
            List<String> retireAliases,
            List<Correction> corrections,
            boolean replayYours
    ) {
    }
}

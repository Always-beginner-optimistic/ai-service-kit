package io.github.alwaysbeginner.aiservicekit.tag;

/**
 * @param suggestion the original proposal, kept for the audit trail
 * @param resolvedTo dictionary name when matched, otherwise the proposed name
 * @param score      cosine similarity that produced the decision, 1.0 for exact
 * @param status     what the caller should do next
 * @param reason     populated only for {@link MatchStatus#REJECTED}
 */
public record MatchResult(
        TagSuggestion suggestion,
        String resolvedTo,
        double score,
        MatchStatus status,
        String reason
) {

    static MatchResult matched(TagSuggestion s, String resolvedTo, double score, MatchStatus status) {
        return new MatchResult(s, resolvedTo, score, status, null);
    }

    static MatchResult reject(TagSuggestion s, String reason) {
        return new MatchResult(s, s.name(), 0.0, MatchStatus.REJECTED, reason);
    }

    public boolean countsAsTag() {
        return status == MatchStatus.MATCHED || status == MatchStatus.PENDING;
    }
}

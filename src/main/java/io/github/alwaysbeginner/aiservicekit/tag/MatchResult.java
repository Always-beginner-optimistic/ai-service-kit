package io.github.alwaysbeginner.aiservicekit.tag;

/**
 * 一个候选标签的裁决结果。
 *
 * @param suggestion 模型原始的提议，原样保留给审计留痕
 * @param resolvedTo 命中时是词典里的标准名，否则是模型给的名字
 * @param score      得出这个结论的余弦分数，精确命中记 1.0
 * @param status     调用方接下来该做什么
 * @param reason     只在 {@link MatchStatus#REJECTED} 时有值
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

    /** 这条结果算不算「用户身上有这个标签」。 */
    public boolean countsAsTag() {
        return status == MatchStatus.MATCHED || status == MatchStatus.PENDING;
    }
}

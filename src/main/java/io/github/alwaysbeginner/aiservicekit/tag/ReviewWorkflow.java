package io.github.alwaysbeginner.aiservicekit.tag;

import java.util.List;

/**
 * 把审核动作写成纯状态迁移，这样规则不接数据库也能测。
 *
 * <ul>
 *   <li><b>APPROVE</b> —— 这个词进词典，use_count 增长，此前卡在这个词上的
 *       待审候选被重跑一遍。</li>
 *   <li><b>REJECT</b> —— 只有待审那一行变了。用户已有的标签一个都不动：
 *       错的是模型，不是这个客户。</li>
 *   <li><b>MERGE</b> —— 源词退休（逻辑删除），目标标签改写成标准名，同时写一条
 *       纠正记录，让日后能解释清楚这次变化。</li>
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
     * @return 调用方需要落库的后续动作；驳回时是空的，因为它除了状态列什么都不写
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
     * @param updated       要回写的那一行
     * @param retireAliases 需要逻辑删除的词典词
     * @param corrections   审计记录，每个被改动的标签一条
     * @param replayYours   是否要重跑等待中的候选
     */
    public record ReviewOutcome(
            PendingTag updated,
            List<String> retireAliases,
            List<Correction> corrections,
            boolean replayYours
    ) {
    }
}

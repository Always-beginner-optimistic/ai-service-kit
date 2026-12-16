package io.github.alwaysbeginner.aiservicekit.tag;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReviewWorkflowTest {

    private static final ReviewWorkflow.PendingTag PENDING =
            new ReviewWorkflow.PendingTag(42L, "脐带护理", MatchStatus.PENDING);

    @Test
    void approveAddsTheWordAndReplaysPendingSuggestions() {
        var outcome = ReviewWorkflow.apply(ReviewAction.APPROVE, PENDING, "脐带护理");

        assertEquals(MatchStatus.MATCHED, outcome.updated().status());
        assertTrue(outcome.retireAliases().isEmpty(), "通过动作不退休任何词");
        assertTrue(outcome.replayYours(), "用过这个词的其它待审行会被重跑");
        assertEquals(1, outcome.corrections().size());
        assertEquals(ReviewAction.APPROVE, outcome.corrections().get(0).action());
    }

    @Test
    void rejectOnlyTouchesThePendingRow() {
        var outcome = ReviewWorkflow.apply(ReviewAction.REJECT, PENDING, null);

        assertEquals(MatchStatus.REJECTED, outcome.updated().status());
        assertTrue(outcome.corrections().isEmpty(), "没有审计记录：词典没被写过");
        assertTrue(outcome.retireAliases().isEmpty());
        assertFalse(outcome.replayYours(), "驳回不能反过来再触发一次匹配");
        assertEquals("脐带护理", outcome.updated().name(), "客户原本的说法保持不变");
    }

    @Test
    void mergeRetiresTheSourceWordAndRewritesTheTarget() {
        var outcome = ReviewWorkflow.apply(ReviewAction.MERGE, PENDING, "新生儿黄疸");

        assertEquals("新生儿黄疸", outcome.updated().name());
        assertEquals(List.of("脐带护理"), outcome.retireAliases(), "旧词被逻辑删除");
        assertEquals("脐带护理", outcome.corrections().get(0).from());
        assertEquals("新生儿黄疸", outcome.corrections().get(0).to());
    }
}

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
        assertTrue(outcome.retireAliases().isEmpty(), "approval retires nothing");
        assertTrue(outcome.replayYours(), "other pending rows that used the word get re-evaluated");
        assertEquals(1, outcome.corrections().size());
        assertEquals(ReviewAction.APPROVE, outcome.corrections().get(0).action());
    }

    @Test
    void rejectOnlyTouchesThePendingRow() {
        var outcome = ReviewWorkflow.apply(ReviewAction.REJECT, PENDING, null);

        assertEquals(MatchStatus.REJECTED, outcome.updated().status());
        assertTrue(outcome.corrections().isEmpty(), "no audit row: nothing was written to the dictionary");
        assertTrue(outcome.retireAliases().isEmpty());
        assertFalse(outcome.replayYours(), "a reject must not retrigger matching");
        assertEquals("脐带护理", outcome.updated().name(), "the user's wording is preserved");
    }

    @Test
    void mergeRetiresTheSourceWordAndRewritesTheTarget() {
        var outcome = ReviewWorkflow.apply(ReviewAction.MERGE, PENDING, "新生儿黄疸");

        assertEquals("新生儿黄疸", outcome.updated().name());
        assertEquals(List.of("脐带护理"), outcome.retireAliases(), "the old word is soft-deleted");
        assertEquals("脐带护理", outcome.corrections().get(0).from());
        assertEquals("新生儿黄疸", outcome.corrections().get(0).to());
    }
}

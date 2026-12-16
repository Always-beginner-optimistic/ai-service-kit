package io.github.alwaysbeginner.aiservicekit.tag;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TagMatcherTest {

    private static final TagMatchProperties PROPS = new TagMatchProperties(0.79, 0.50);
    private static final List<String> EVIDENCE = List.of("E_001", "E_002", "M_001");

    private final TagMatcher matcher = new TagMatcher(PROPS);

    @Test
    void canonicalNameMatchesExactly() {
        MatchResult r = matcher.match(
                new TagSuggestion("新生儿黄疸", 0.92, List.of("E_001")), EVIDENCE);

        assertEquals(MatchStatus.MATCHED, r.status());
        assertEquals("新生儿黄疸", r.resolvedTo());
        assertEquals(1.0, r.score());
    }

    @Test
    void aliasResolvesToTheCanonicalName() {
        MatchResult r = matcher.match(
                new TagSuggestion("肚子胀", 0.88, List.of("M_001")), EVIDENCE);

        assertEquals(MatchStatus.MATCHED, r.status());
        assertEquals("肠胀气", r.resolvedTo(), "the alias is replaced by the dictionary name");
    }

    @Test
    void inventedEvidenceIsRejectedBeforeAnyScoring() {
        MatchResult r = matcher.match(
                new TagSuggestion("新生儿黄疸", 0.99, List.of("E_999")), EVIDENCE);

        assertEquals(MatchStatus.REJECTED, r.status());
        assertTrue(r.reason().contains("evidence"));
        assertFalse(r.countsAsTag());
    }

    @Test
    void emptyEvidenceIsRejected() {
        MatchResult r = matcher.match(
                new TagSuggestion("新生儿黄疸", 0.99, List.of()), EVIDENCE);

        assertEquals(MatchStatus.REJECTED, r.status());
        assertTrue(r.reason().contains("no evidence"));
    }

    @Test
    void outOfRangeConfidenceIsRejected() {
        MatchResult r = matcher.match(
                new TagSuggestion("新生儿黄疸", 1.4, List.of("E_001")), EVIDENCE);

        assertEquals(MatchStatus.REJECTED, r.status());
    }

    @Test
    void similarButNotIdenticalNameLandsInTheReviewBand() {
        // Four of the eight bigrams are shared, which puts the pair at ~0.71:
        // related enough that dropping it would lose signal, different enough
        // that a human should decide.
        MatchResult r = matcher.match(
                new TagSuggestion("新生儿黄疸日常护理", 0.71, List.of("E_002")), EVIDENCE);

        assertEquals(MatchStatus.PENDING, r.status(), "scored " + r.score());
        assertTrue(r.score() >= 0.50 && r.score() < 0.79, "should sit in the band, got " + r.score());
        assertEquals("新生儿黄疸", r.resolvedTo());
        assertTrue(r.countsAsTag(), "a pending tag still attaches, it just waits for review");
    }

    @Test
    void aSuffixAddedToAnExactNameStillAutoMatches() {
        // The counterweight to the review-band case above: adding 护理 to a
        // four-character label only dilutes the vector to ~0.82, so the demo
        // accepts it silently rather than queueing every variant forever.
        MatchResult r = matcher.match(
                new TagSuggestion("新生儿黄疸护理", 0.71, List.of("E_002")), EVIDENCE);

        assertEquals(MatchStatus.MATCHED, r.status(), "scored " + r.score());
        assertEquals("新生儿黄疸", r.resolvedTo());
    }

    @Test
    void unrelatedVocabularyStaysNew() {
        MatchResult r = matcher.match(
                new TagSuggestion("脐带护理", 0.64, List.of("E_001")), EVIDENCE);

        assertEquals(MatchStatus.NEW, r.status());
        assertEquals("脐带护理", r.resolvedTo(), "new vocabulary keeps its own wording");
        assertFalse(r.countsAsTag());
    }
}

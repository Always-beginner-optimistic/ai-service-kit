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
        assertEquals("肠胀气", r.resolvedTo(), "别名会被替换成词典里的标准名");
    }

    @Test
    void inventedEvidenceIsRejectedBeforeAnyScoring() {
        MatchResult r = matcher.match(
                new TagSuggestion("新生儿黄疸", 0.99, List.of("E_999")), EVIDENCE);

        assertEquals(MatchStatus.REJECTED, r.status());
        assertTrue(r.reason().contains("证据"), "驳回原因应说明是证据问题，实际是：" + r.reason());
        assertFalse(r.countsAsTag());
    }

    @Test
    void emptyEvidenceIsRejected() {
        MatchResult r = matcher.match(
                new TagSuggestion("新生儿黄疸", 0.99, List.of()), EVIDENCE);

        assertEquals(MatchStatus.REJECTED, r.status());
        assertTrue(r.reason().contains("没有引用"), "实际是：" + r.reason());
    }

    @Test
    void outOfRangeConfidenceIsRejected() {
        MatchResult r = matcher.match(
                new TagSuggestion("新生儿黄疸", 1.4, List.of("E_001")), EVIDENCE);

        assertEquals(MatchStatus.REJECTED, r.status());
    }

    @Test
    void similarButNotIdenticalNameLandsInTheReviewBand() {
        // 八个二元组里重合四个，这一对落在 ~0.71：相关到丢了可惜，
        // 又不够像到可以让机器替人做决定。
        MatchResult r = matcher.match(
                new TagSuggestion("新生儿黄疸日常护理", 0.71, List.of("E_002")), EVIDENCE);

        assertEquals(MatchStatus.PENDING, r.status(), "实得分 " + r.score());
        assertTrue(r.score() >= 0.50 && r.score() < 0.79, "应落在审核带内，实际 " + r.score());
        assertEquals("新生儿黄疸", r.resolvedTo());
        assertTrue(r.countsAsTag(), "待审标签照样挂上去，只是等着人来确认");
    }

    @Test
    void aSuffixAddedToAnExactNameStillAutoMatches() {
        // 上面审核带的反例：给四字标签加个「护理」，向量只稀释到 ~0.82，
        // 所以这里直接采纳，否则每一堆变体都要排队等人。
        MatchResult r = matcher.match(
                new TagSuggestion("新生儿黄疸护理", 0.71, List.of("E_002")), EVIDENCE);

        assertEquals(MatchStatus.MATCHED, r.status(), "实得分 " + r.score());
        assertEquals("新生儿黄疸", r.resolvedTo());
    }

    @Test
    void unrelatedVocabularyStaysNew() {
        MatchResult r = matcher.match(
                new TagSuggestion("脐带护理", 0.64, List.of("E_001")), EVIDENCE);

        assertEquals(MatchStatus.NEW, r.status());
        assertEquals("脐带护理", r.resolvedTo(), "新词保留它自己的说法");
        assertFalse(r.countsAsTag());
    }
}

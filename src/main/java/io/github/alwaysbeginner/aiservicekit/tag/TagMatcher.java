package io.github.alwaysbeginner.aiservicekit.tag;

import java.util.List;

/**
 * Three passes over one proposal, cheapest first:
 *
 * <ol>
 *   <li><b>Validate</b> — drop proposals that are empty, out of range, or cite
 *       evidence the caller never supplied. This is the step that catches a
 *       model that decided to invent an event id.</li>
 *   <li><b>Exact</b> — canonical name, then alias. No fuzzy logic: when an alias
 *       matches, the answer is not a maybe.</li>
 *   <li><b>Similarity</b> — cosine against the dictionary, banded by two
 *       thresholds. Above {@code autoMatchAt} accept silently, between the
 *       thresholds queue for review, below {@code reviewFrom} keep as new
 *       vocabulary.</li>
 * </ol>
 *
 * <p>The ordering is deliberate: the expensive step only runs on proposals that
 * survived both cheap ones, and a rejected proposal never reaches the matcher
 * at all.</p>
 */
public class TagMatcher {

    private final TagMatchProperties props;

    public TagMatcher(TagMatchProperties props) {
        this.props = props;
    }

    public MatchResult match(TagSuggestion suggestion, List<String> allowedEvidenceIds) {
        String name = suggestion.name() == null ? "" : suggestion.name().trim();
        if (name.isEmpty()) {
            return MatchResult.reject(suggestion, "empty name");
        }
        if (suggestion.confidence() < 0.0 || suggestion.confidence() > 1.0) {
            return MatchResult.reject(suggestion, "confidence out of range");
        }
        if (!allowedEvidenceIds.containsAll(suggestion.evidenceIds())) {
            return MatchResult.reject(suggestion, "evidence id not supplied to the model");
        }
        if (suggestion.evidenceIds().isEmpty()) {
            return MatchResult.reject(suggestion, "no evidence cited");
        }

        var exact = TagDictionary.byExactOrAlias(name);
        if (exact.isPresent()) {
            return MatchResult.matched(suggestion, exact.get().name(), 1.0, MatchStatus.MATCHED);
        }

        TagEntry best = null;
        double bestScore = 0.0;
        for (TagEntry entry : TagDictionary.all()) {
            double score = CosineSimilarity.score(name, entry.name());
            if (score > bestScore) {
                bestScore = score;
                best = entry;
            }
        }

        if (best != null && bestScore >= props.autoMatchAt()) {
            return MatchResult.matched(suggestion, best.name(), bestScore, MatchStatus.MATCHED);
        }
        if (best != null && bestScore >= props.reviewFrom()) {
            return MatchResult.matched(suggestion, best.name(), bestScore, MatchStatus.PENDING);
        }
        return MatchResult.matched(suggestion, name, bestScore, MatchStatus.NEW);
    }
}

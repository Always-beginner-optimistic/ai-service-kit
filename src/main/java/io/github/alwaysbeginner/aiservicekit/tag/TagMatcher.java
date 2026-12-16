package io.github.alwaysbeginner.aiservicekit.tag;

import java.util.List;

/**
 * 一个候选标签依次过三道关，先便宜后昂贵：
 *
 * <ol>
 *   <li><b>校验</b> —— 空名、置信度越界、引用了调用方根本没给的证据 id，
 *       直接丢掉。这一步抓的就是「模型自己编了个事件 id」。</li>
 *   <li><b>精确</b> —— 先比标准名，再比别名。这里不放模糊逻辑：
 *       别名命中就是命中，不存在「大概算命中」。</li>
 *   <li><b>相似度</b> —— 和词典逐个算余弦，用两个阈值切成三段：
 *       高于 {@code autoMatchAt} 直接采纳；介于两阈值之间转人工审核；
 *       低于 {@code reviewFrom} 当成新词收着。</li>
 * </ol>
 *
 * <p>顺序是有意安排的：贵的那步只跑在两道便宜关卡都活下来的候选上，
 * 而被判 REJECTED 的候选压根不会进到这里。</p>
 */
public class TagMatcher {

    private final TagMatchProperties props;

    public TagMatcher(TagMatchProperties props) {
        this.props = props;
    }

    public MatchResult match(TagSuggestion suggestion, List<String> allowedEvidenceIds) {
        String name = suggestion.name() == null ? "" : suggestion.name().trim();
        if (name.isEmpty()) {
            return MatchResult.reject(suggestion, "标签名为空");
        }
        if (suggestion.confidence() < 0.0 || suggestion.confidence() > 1.0) {
            return MatchResult.reject(suggestion, "置信度越界");
        }
        if (!allowedEvidenceIds.containsAll(suggestion.evidenceIds())) {
            return MatchResult.reject(suggestion, "引用了未提供给模型的证据 id");
        }
        if (suggestion.evidenceIds().isEmpty()) {
            return MatchResult.reject(suggestion, "没有引用任何证据");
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

package io.github.alwaysbeginner.aiservicekit.tag;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tags")
public class TagController {

    private final TagMatcher matcher;

    public TagController(TagMatchProperties props) {
        this.matcher = new TagMatcher(props);
    }

    /**
     * {@code curl -X POST localhost:8080/api/tags/match -H 'Content-Type: application/json'
     * -d '{"evidenceIds":["E_001","M_001"],"suggestions":[{"name":"肚子胀","confidence":0.9,"evidenceIds":["M_001"]}]}'}
     * <p>返回里 {@code results} 是逐个候选的裁决，其余四个数字是各状态的计数，
     * 方便一眼看出这一批里有多少要转人工。</p>
     */
    @PostMapping("/match")
    public Map<String, Object> match(@RequestBody MatchRequest request) {
        List<MatchResult> results = new ArrayList<>();
        for (TagSuggestion suggestion : request.suggestions()) {
            results.add(matcher.match(suggestion, request.evidenceIds()));
        }

        long matched = results.stream().filter(r -> r.status() == MatchStatus.MATCHED).count();
        long pending = results.stream().filter(r -> r.status() == MatchStatus.PENDING).count();
        long rejected = results.stream().filter(r -> r.status() == MatchStatus.REJECTED).count();
        long fresh = results.stream().filter(r -> r.status() == MatchStatus.NEW).count();

        return Map.of(
                "matched", matched,
                "pending", pending,
                "rejected", rejected,
                "new", fresh,
                "results", results);
    }

    @GetMapping("/dictionary")
    public List<TagEntry> dictionary() {
        return TagDictionary.all();
    }

    /**
     * @param evidenceIds 本次调用提供给模型的全部证据 id，是校验候选的边界
     */
    public record MatchRequest(List<String> evidenceIds, List<TagSuggestion> suggestions) {
    }
}

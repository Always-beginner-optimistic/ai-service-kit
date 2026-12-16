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

    public record MatchRequest(List<String> evidenceIds, List<TagSuggestion> suggestions) {
    }
}

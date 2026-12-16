package io.github.alwaysbeginner.aiservicekit.tag;

/**
 * What the model claims about one tag. {@code evidenceIds} are the alias keys
 * it was asked to cite; {@code suggestionKey} links the claim back to a pending
 * row so an approval reviewer can see where it came from.
 */
public record TagSuggestion(
        String name,
        double confidence,
        java.util.List<String> evidenceIds
) {

    public TagSuggestion {
        evidenceIds = evidenceIds == null ? java.util.List.of() : java.util.List.copyOf(evidenceIds);
    }
}

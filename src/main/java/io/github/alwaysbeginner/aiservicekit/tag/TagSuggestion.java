package io.github.alwaysbeginner.aiservicekit.tag;

/**
 * 模型对某一个标签的说法。
 *
 * <p>{@code evidenceIds} 是要求它引用、且必须是调用方给过的那批别名键；
 * 保留原始提议是为了审核的人能看见这条结论是从哪种说法来的。</p>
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

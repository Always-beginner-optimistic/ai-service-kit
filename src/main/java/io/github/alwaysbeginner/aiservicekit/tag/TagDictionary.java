package io.github.alwaysbeginner.aiservicekit.tag;

import java.util.List;
import java.util.Optional;

/**
 * The tags a caregiver could plausibly be described with. Kept in code so the
 * demo runs without a database; a real deployment loads the same shape from a
 * dictionary table with a {@code use_count} column.
 */
public final class TagDictionary {

    private static final List<TagEntry> ENTRIES = List.of(
            new TagEntry("新生儿黄疸", "黄疸;皮肤发黄", "喂养照护"),
            new TagEntry("肠胀气", "胀气;肚子胀;腹部不适", "喂养照护"),
            new TagEntry("母乳喂养", "母乳;亲喂;背奶", "喂养方式"),
            new TagEntry("混合喂养", "混合;奶粉加母乳", "喂养方式"),
            new TagEntry("睡眠问题", "夜醒;入睡困难;黑白颠倒", "作息睡眠"),
            new TagEntry("湿疹", "红疹;皮肤过敏", "健康问题"),
            new TagEntry("产后恢复", "盆底;腹直肌;恶露", "妈妈健康"),
            new TagEntry("情绪焦虑", "焦虑;心情低落;压力大", "心理状态"),
            new TagEntry("预约意向", "想预约;想咨询;看房", "购买意向"),
            new TagEntry("价格敏感", "太贵;优惠;预算", "购买意向")
    );

    private TagDictionary() {
    }

    public static List<TagEntry> all() {
        return ENTRIES;
    }

    public static Optional<TagEntry> byName(String name) {
        return ENTRIES.stream().filter(e -> e.name().equals(name)).findFirst();
    }

    /**
     * Canonical name wins over an alias; an alias only matches when it equals
     * the whole candidate, never a substring — "睡" must not become 睡眠问题.
     */
    public static Optional<TagEntry> byExactOrAlias(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return Optional.empty();
        }
        String trimmed = candidate.trim();
        Optional<TagEntry> exact = byName(trimmed);
        if (exact.isPresent()) {
            return exact;
        }
        return ENTRIES.stream()
                .filter(e -> List.of(e.alias().split(";")).contains(trimmed))
                .findFirst();
    }
}

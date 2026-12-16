package io.github.alwaysbeginner.aiservicekit.tag;

import java.util.Locale;

/**
 * 一个候选标签对照词典之后的去向。
 */
public enum MatchStatus {
    /** 命中了标准名或别名，可以原样写入。 */
    MATCHED,
    /** 够接近、有用，但还没接近到可以信任：排进人工审核。 */
    PENDING,
    /** 新词，需要人来决定是收录还是丢掉。 */
    NEW,
    /** 模型引用了根本没给它的证据，这是提示词被注入的味道。 */
    REJECTED;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}

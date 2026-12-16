package io.github.alwaysbeginner.aiservicekit.tag;

/**
 * 一条模型被允许提议的标签词条。
 *
 * @param name     词典里的标准名，例如 {@code 肠胀气}
 * @param alias    别名，用分号分隔，例如 {@code 胀气;肚子胀}
 * @param category 粗分类，例如 {@code 喂养照护}
 */
public record TagEntry(String name, String alias, String category) {
}

package io.github.alwaysbeginner.aiservicekit.tag;

/**
 * One textbook tag the model is allowed to propose.
 *
 * @param name    canonical dictionary name, e.g. {@code 肠胀气}
 * @param alias   comma-free alternatives, e.g. {@code 胀气;肚子胀}
 * @param category coarse class, e.g. {@code 照护问题}
 */
public record TagEntry(String name, String alias, String category) {
}

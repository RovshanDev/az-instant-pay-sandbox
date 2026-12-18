package io.github.rovshandev.instantpay.account;

import io.github.rovshandev.instantpay.common.ApiException;

import java.util.Locale;

/** What a person can give instead of an IBAN. Each type has its own format and is stored in one normal form. */
public enum AliasType {
    PHONE("\\+994\\d{9}"),
    EMAIL("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"),
    FIN("[0-9A-Z]{7}"),
    VOEN("\\d{10}");

    private final String pattern;

    AliasType(String pattern) {
        this.pattern = pattern;
    }

    /** "+994 55 111-22-33" -> "+994551112233", "Aysel@Example.az" -> "aysel@example.az". */
    public String normalize(String raw) {
        if (raw == null) {
            throw ApiException.invalid("INVALID_ALIAS", "Alias value is required");
        }
        String value = switch (this) {
            case PHONE -> raw.replaceAll("[\\s()-]", "");
            case EMAIL -> raw.strip().toLowerCase(Locale.ROOT);
            case FIN -> raw.strip().toUpperCase(Locale.ROOT);
            case VOEN -> raw.strip();
        };
        if (!value.matches(pattern)) {
            throw ApiException.invalid("INVALID_ALIAS", "Not a valid " + name() + ": " + raw);
        }
        return value;
    }
}

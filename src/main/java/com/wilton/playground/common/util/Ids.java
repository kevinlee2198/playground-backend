package com.wilton.playground.common.util;

import java.util.Optional;

public final class Ids {

    private Ids() {}

    /** The id that the text is in plain decimal digits, or empty: {@link Long#parseLong} also reads "+5" and "-5". */
    public static Optional<Long> parse(String text) {
        if (!text.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return Optional.empty();
        }
        try {
            return Optional.of(Long.parseLong(text));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}

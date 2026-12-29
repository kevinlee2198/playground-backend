package com.wilton.playground.common.util;

import java.util.Optional;

public final class Ids {

    private Ids() {}

    /** For an address that anybody can type: text that is no id is answered like the id of nothing. */
    public static Optional<Long> parse(String text) {
        try {
            return Optional.of(Long.parseLong(text));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}

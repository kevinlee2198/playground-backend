package com.wilton.playground.common.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.assertArg;

public final class EventMatchers {

    private EventMatchers() {}

    public static <T> T sameEventAs(T expected) {
        return assertArg(actual -> assertThat(actual)
                .usingRecursiveComparison()
                .withStrictTypeChecking()
                .ignoringFields("eventId")
                .isEqualTo(expected));
    }
}

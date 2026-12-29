package com.wilton.playground.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IdsTest {

    @Test
    void plainDigits_areAnId() {
        assertThat(Ids.parse("12")).contains(12L);
    }

    @ParameterizedTest(name = "[{index}]")
    @ValueSource(strings = {"", " 12 ", "+5", "-5", "١٢", "metro/hoops", "9223372036854775808"})
    void anythingElse_isNoId(String text) {
        assertThat(Ids.parse(text)).isEmpty();
    }
}

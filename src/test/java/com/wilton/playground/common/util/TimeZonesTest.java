package com.wilton.playground.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class TimeZonesTest {

    @ParameterizedTest
    @ValueSource(strings = {"America/New_York", "UTC"})
    void isKnown_aNameOfTheZoneList_isTrue(String timeZone) {
        assertThat(TimeZones.isKnown(timeZone)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"GMT+5", "Z", "+05:00", "America/Nowhere"})
    void isKnown_anythingElse_isFalse(String timeZone) {
        assertThat(TimeZones.isKnown(timeZone)).isFalse();
    }
}

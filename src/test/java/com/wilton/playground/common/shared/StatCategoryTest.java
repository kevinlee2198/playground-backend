package com.wilton.playground.common.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

@Tag("conventions")
class StatCategoryTest {

    @ParameterizedTest
    @EnumSource(SportType.class)
    void everySport_hasACategory(SportType sportType) {
        assertThat(StatCategory.of(sportType)).isNotEmpty();
    }
}

package com.wilton.playground.statistic.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.StatCategory;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.util.StringUtils;

@Tag("conventions")
class GameStatsControllerTest {

    @ParameterizedTest
    @EnumSource(StatCategory.class)
    void everyCategory_isAnsweredWithTheRowTypeOfItsName(StatCategory category) {
        assertThat(GameStatsController.rowType(category).getSimpleName())
                .isEqualTo(StringUtils.capitalize(category.fieldName()) + "StatsGraphQLDto");
    }
}

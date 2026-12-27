package com.wilton.playground.statistic.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.wilton.playground.common.shared.StatCategory;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.util.StringUtils;

@Tag("conventions")
class StatisticCategoriesTest {

    private final StatisticCategories categories = new StatisticCategories(
            mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock());

    @ParameterizedTest
    @EnumSource(StatCategory.class)
    void everyCategory_hasTheRowsOfItsName(StatCategory category) {
        StatisticCategory<?> found = categories.of(category);

        assertThat(found.statCategory()).isEqualTo(category);
        assertThat(found.sheet().newRow().get().getClass().getSimpleName())
                .isEqualTo(StringUtils.capitalize(category.fieldName()) + "Stats");
    }
}

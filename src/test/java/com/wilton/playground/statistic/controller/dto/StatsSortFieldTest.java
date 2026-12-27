package com.wilton.playground.statistic.controller.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.api.SortFieldGraphQLDto;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.statistic.domain.StatSheets;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;

@Tag("conventions")
class StatsSortFieldTest {

    @ParameterizedTest
    @EnumSource
    void everySortValue_ordersByThePropertyItNames(StatCategory category) {
        Class<?> entity = StatSheets.entityOf(category);
        Class<?> sortField = ClassUtils.resolveClassName(
                "%s.%sSortFieldInputGraphQLDto".formatted(getClass().getPackageName(), entity.getSimpleName()), null);

        assertThat(sortField.getEnumConstants()).isNotEmpty().allSatisfy(value -> {
            String property = ((SortFieldGraphQLDto) value).getEntityProperty();
            assertThat(property).startsWithIgnoringCase(((Enum<?>) value).name().replace("_", ""));
            assertThat(ReflectionUtils.findField(entity, property))
                    .as("%s of %s", property, entity.getSimpleName())
                    .isNotNull();
        });
    }
}

package com.wilton.playground.statistic.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.util.StringUtils;

@Tag("conventions")
class GameStatsControllerTest {

    @ParameterizedTest
    @EnumSource(StatCategory.class)
    void everyCategory_isAnsweredWithTheRowTypeOfItsName(StatCategory category) {
        assertThat(GameStatsController.rowType(category).getSimpleName())
                .isEqualTo(StringUtils.capitalize(category.fieldName()) + "StatsGraphQLDto");
    }

    @Test
    void everyStatisticDto_isTheRowTypeOfACategory() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(AbstractStatisticGraphQLDto.class));
        List<String> dtos = scanner.findCandidateComponents(AbstractStatisticGraphQLDto.class.getPackageName()).stream()
                .map(BeanDefinition::getBeanClassName)
                .toList();

        assertThat(Arrays.stream(StatCategory.values())
                        .map(category -> GameStatsController.rowType(category).getName()))
                .containsExactlyInAnyOrderElementsOf(dtos);
    }
}

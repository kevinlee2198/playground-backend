package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.integration.AbstractIntegrationTest;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLTypeUtil;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.EntityType;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.execution.GraphQlSource;
import org.springframework.util.StringUtils;

@Tag("conventions")
class StatCategorySchemaTest extends AbstractIntegrationTest {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private GraphQlSource graphQlSource;

    @Test
    void everyStatisticsEntity_hasACategory() {
        List<String> entities = entityManagerFactory.getMetamodel().getEntities().stream()
                .map(EntityType::getJavaType)
                .filter(AbstractStatistic.class::isAssignableFrom)
                .map(Class::getSimpleName)
                .toList();

        assertThat(Arrays.stream(StatCategory.values()).map(StatCategorySchemaTest::entityOf))
                .containsExactlyInAnyOrderElementsOf(entities);
    }

    @Test
    void everyCategory_isAFieldOfGameStats_withTheRowsOfItsEntity() {
        Map<String, String> fields = graphQlSource.schema().getObjectType("GameStats").getFieldDefinitions().stream()
                .collect(Collectors.toMap(
                        GraphQLFieldDefinition::getName, field -> GraphQLTypeUtil.simplePrint(field.getType())));

        assertThat(fields)
                .containsExactlyInAnyOrderEntriesOf(Arrays.stream(StatCategory.values())
                        .collect(Collectors.toMap(
                                StatCategory::fieldName, category -> "[%s!]".formatted(entityOf(category)))));
    }

    private static String entityOf(StatCategory category) {
        return StringUtils.capitalize(category.fieldName()) + "Stats";
    }
}

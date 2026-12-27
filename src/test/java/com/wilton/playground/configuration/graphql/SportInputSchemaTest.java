package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.GameMetadataInputGraphQLDto;
import com.wilton.playground.integration.AbstractIntegrationTest;
import graphql.schema.GraphQLInputObjectField;
import graphql.schema.GraphQLInputObjectType;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.execution.GraphQlSource;

@Tag("conventions")
class SportInputSchemaTest extends AbstractIntegrationTest {

    @Autowired
    private GraphQlSource graphQlSource;

    static Stream<Arguments> sportInputs() {
        return Stream.of(
                arguments("GameSportInput", GameSportInputGraphQLDto.class),
                arguments("GameMetadataInput", GameMetadataInputGraphQLDto.class));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sportInputs")
    void everySport_isAFieldOfTheInput(String typeName, Class<?> record) {
        List<String> sports = Arrays.stream(SportType.values())
                .map(sport -> sport.name().toLowerCase(Locale.ROOT))
                .toList();

        assertThat(inputType(typeName).isOneOf()).isTrue();
        assertThat(settingsBySportInTheSchema(typeName))
                .as("the sports of %s in the schema", typeName)
                .containsOnlyKeys(sports);
        assertThat(settingsBySportInJava(record))
                .as("the sports of %s", record.getSimpleName())
                .containsOnlyKeys(sports);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sportInputs")
    void everySettingOfTheSchema_isReadByTheRecordOfItsSport(String typeName, Class<?> record) {
        assertThat(settingsBySportInJava(record))
                .containsExactlyInAnyOrderEntriesOf(settingsBySportInTheSchema(typeName));
    }

    private Map<String, Set<String>> settingsBySportInTheSchema(String typeName) {
        return inputType(typeName).getFieldDefinitions().stream()
                .collect(Collectors.toMap(
                        GraphQLInputObjectField::getName,
                        sport -> ((GraphQLInputObjectType) sport.getType())
                                .getFieldDefinitions().stream()
                                        .map(GraphQLInputObjectField::getName)
                                        .collect(Collectors.toSet())));
    }

    private GraphQLInputObjectType inputType(String typeName) {
        GraphQLInputObjectType type =
                (GraphQLInputObjectType) graphQlSource.schema().getType(typeName);
        assertThat(type).as(typeName).isNotNull();
        return type;
    }

    private static Map<String, Set<String>> settingsBySportInJava(Class<?> record) {
        return Arrays.stream(record.getRecordComponents())
                .collect(Collectors.toMap(
                        RecordComponent::getName,
                        sport -> Arrays.stream(sport.getType().getRecordComponents())
                                .map(RecordComponent::getName)
                                .collect(Collectors.toSet())));
    }
}

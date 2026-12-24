package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.wilton.playground.integration.AbstractIntegrationTest;
import com.wilton.playground.statistic.domain.StatField;
import com.wilton.playground.statistic.domain.StatFieldKind;
import com.wilton.playground.statistic.domain.StatSheet;
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import graphql.schema.GraphQLEnumType;
import graphql.schema.GraphQLEnumValueDefinition;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLInputObjectField;
import graphql.schema.GraphQLInputObjectType;
import graphql.schema.GraphQLNamedSchemaElement;
import graphql.schema.GraphQLNamedType;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLTypeUtil;
import graphql.schema.GraphQLUnionType;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.execution.GraphQlSource;

class StatsSaveSchemaTest extends AbstractIntegrationTest {

    @Autowired
    private GraphQlSource graphQlSource;

    static Stream<Arguments> categories() {
        return Stream.of(
                arguments("Basketball", BasketballStats.SHEET),
                arguments("FootballOffensive", FootballOffensiveStats.SHEET),
                arguments("FootballDefensive", FootballDefensiveStats.SHEET),
                arguments("FootballSpecialTeams", FootballSpecialTeamsStats.SHEET),
                arguments("Pickleball", PickleballStats.SHEET),
                arguments("Tennis", TennisStats.SHEET),
                arguments("BaseballBatting", BaseballBattingStats.SHEET),
                arguments("BaseballPitching", BaseballPitchingStats.SHEET),
                arguments("BaseballFielding", BaseballFieldingStats.SHEET),
                arguments("Volleyball", VolleyballStats.SHEET));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("categories")
    void everyCategory_takesTheSameInput(String category, StatSheet<?> sheet) {
        assertThat(inputFields("Save" + category + "StatsInput"))
                .containsExactlyInAnyOrderEntriesOf(
                        Map.of("gameId", "ID!", "requestId", "ID!", "stats", "[" + category + "StatsChange!]!"));
        assertThat(inputFields(category + "StatsChange"))
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        "userId", "ID!",
                        "set", category + "StatsValues",
                        "increments", "[" + category + "StatIncrement!]",
                        "expect", category + "StatsValues"));
        assertThat(inputFields(category + "StatIncrement"))
                .containsExactlyInAnyOrderEntriesOf(Map.of("field", category + "StatField!", "by", "Int!"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("categories")
    void everyCategory_namesItsFieldsInTheSchemaAsInItsSheet(String category, StatSheet<?> sheet) {
        assertThat(inputFields(category + "StatsValues"))
                .containsExactlyInAnyOrderEntriesOf(
                        sheet.fields().stream().collect(Collectors.toMap(StatField::name, StatsSaveSchemaTest::type)));
        assertThat(enumValues(category + "StatField"))
                .containsExactlyElementsOf(sheet.fields().stream()
                        .filter(field -> field.kind() != StatFieldKind.FLAG)
                        .map(field -> field.name().replaceAll("([A-Z])", "_$1").toUpperCase(Locale.ROOT))
                        .toList());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("categories")
    void everyCategory_givesTheSameAnswers(String category, StatSheet<?> sheet) {
        assertThat(outputFields("Save" + category + "StatsResponse"))
                .containsExactlyInAnyOrderEntriesOf(
                        Map.of("stats", "[" + category + "Stats!]!", "refused", "[RefusedStatChange!]!"));
        assertThat(((GraphQLUnionType) schema().getType("Save" + category + "StatsResult"))
                        .getTypes().stream().map(GraphQLNamedType::getName))
                .containsExactlyInAnyOrder(
                        "Save" + category + "StatsResponse",
                        "NotFoundError",
                        "NotAllowedError",
                        "InputViolationsError",
                        "ReadOnlyError");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("categories")
    void everyCategory_isDescribedInTheSameWords(String category, StatSheet<?> sheet) {
        Map<String, String> descriptions = descriptions(category);
        if (category.equals("BaseballPitching")) {
            assertThat(descriptions.put("increment.by", "null")).isEqualTo("For INNINGS_PITCHED the number of outs.");
        }

        assertThat(descriptions).isEqualTo(descriptions("Basketball"));
    }

    @Test
    void requestId_saysHowLongARequestIsRemembered() {
        assertThat(descriptions("Basketball").get("input.requestId"))
                .contains("remembered for seven days", "after that is taken as new");
    }

    @Test
    void savedStats_sayThatAPlayerWithoutAStoredRowIsAbsent() {
        assertThat(descriptions("Basketball").get("response.stats"))
                .contains("The rows this save stored", "A player for whom nothing was stored is absent");
    }

    @Test
    void refusedStatChange_namesThePlayerAndTheField() {
        assertThat(outputFields("RefusedStatChange"))
                .containsExactlyInAnyOrderEntriesOf(Map.of("userId", "ID!", "field", "String!"));
    }

    @Test
    void theErrorsOnlyTheStatisticsSavesUsed_areGone() {
        assertThat(schema().getType("InvalidSportTypeError")).isNull();
    }

    private static String type(StatField<?> field) {
        return switch (field.kind()) {
            case COUNT, SIGNED_YARDS -> "Int";
            case INNINGS -> "Float";
            case FLAG -> "Boolean";
        };
    }

    private Map<String, String> descriptions(String category) {
        Map<String, String> types = Map.of(
                "input", "Save" + category + "StatsInput",
                "change", category + "StatsChange",
                "increment", category + "StatIncrement",
                "field", category + "StatField",
                "values", category + "StatsValues",
                "response", "Save" + category + "StatsResponse",
                "result", "Save" + category + "StatsResult");
        Map<String, String> descriptions = new TreeMap<>();
        types.forEach((part, typeName) -> {
            GraphQLNamedSchemaElement type = (GraphQLNamedSchemaElement) schema().getType(typeName);
            descriptions.put(part, String.valueOf(type.getDescription()));
            if (!part.equals("values")) {
                type.getChildren().stream()
                        .filter(child ->
                                child instanceof GraphQLInputObjectField || child instanceof GraphQLFieldDefinition)
                        .map(GraphQLNamedSchemaElement.class::cast)
                        .forEach(field ->
                                descriptions.put(part + "." + field.getName(), String.valueOf(field.getDescription())));
            }
        });
        return descriptions;
    }

    private GraphQLSchema schema() {
        return graphQlSource.schema();
    }

    private Map<String, String> inputFields(String typeName) {
        GraphQLInputObjectType type = (GraphQLInputObjectType) schema().getType(typeName);
        assertThat(type).as(typeName).isNotNull();
        return type.getFieldDefinitions().stream()
                .collect(Collectors.toMap(
                        field -> field.getName(), field -> GraphQLTypeUtil.simplePrint(field.getType())));
    }

    private Map<String, String> outputFields(String typeName) {
        GraphQLObjectType type = schema().getObjectType(typeName);
        assertThat(type).as(typeName).isNotNull();
        return type.getFieldDefinitions().stream()
                .collect(Collectors.toMap(
                        field -> field.getName(), field -> GraphQLTypeUtil.simplePrint(field.getType())));
    }

    private List<String> enumValues(String typeName) {
        GraphQLEnumType type = (GraphQLEnumType) schema().getType(typeName);
        assertThat(type).as(typeName).isNotNull();
        return type.getValues().stream()
                .map(GraphQLEnumValueDefinition::getName)
                .toList();
    }
}

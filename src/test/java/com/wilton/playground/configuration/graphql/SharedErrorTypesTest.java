package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.wilton.playground.common.controller.dto.error.NotAllowedReason;
import com.wilton.playground.common.controller.dto.error.NotFoundSubject;
import com.wilton.playground.common.controller.dto.error.ReadOnlySubject;
import com.wilton.playground.common.shared.ViolationCode;
import com.wilton.playground.integration.AbstractIntegrationTest;
import graphql.schema.GraphQLEnumType;
import graphql.schema.GraphQLEnumValueDefinition;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLTypeUtil;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.execution.GraphQlSource;

class SharedErrorTypesTest extends AbstractIntegrationTest {

    @Autowired
    private GraphQlSource graphQlSource;

    @Test
    void sharedErrors_haveTheirFieldsAndNoOthers() {
        assertThat(fields("InputViolationsError"))
                .containsExactlyInAnyOrderEntriesOf(Map.of("message", "String!", "violations", "[InputViolation!]!"));
        assertThat(fields("NotFoundError"))
                .containsExactlyInAnyOrderEntriesOf(
                        Map.of("message", "String!", "subject", "NotFoundSubject!", "ids", "[ID!]!"));
        assertThat(fields("NotAllowedError"))
                .containsExactlyInAnyOrderEntriesOf(Map.of("message", "String!", "reason", "NotAllowedReason!"));
        assertThat(fields("ReadOnlyError"))
                .containsExactlyInAnyOrderEntriesOf(Map.of("message", "String!", "subject", "ReadOnlySubject!"));
    }

    @Test
    void inputViolation_saysWhereWhatAndTheLimit() {
        assertThat(fields("InputViolation"))
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        "path", "[String!]!",
                        "code", "ViolationCode!",
                        "min", "Float",
                        "max", "Float",
                        "earliest", "Date",
                        "latest", "Date"));
        assertThat(type("InputViolation").getInterfaces()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"InputViolationsError", "NotFoundError", "NotAllowedError", "ReadOnlyError"})
    void sharedErrors_implementError_andAreDocumented(String name) {
        assertThat(type(name).getInterfaces())
                .extracting(implemented -> implemented.getName())
                .containsExactly("Error");
        assertThat(type(name).getDescription()).isNotBlank();
    }

    @Test
    void sharedErrorEnums_holdTheValuesInUse() {
        assertThat(values("ViolationCode"))
                .containsExactlyInAnyOrder(
                        "TOO_FEW",
                        "TOO_MANY",
                        "OUT_OF_RANGE",
                        "INVALID_FORMAT",
                        "WRONG_SPORT",
                        "DUPLICATE",
                        "NOT_PART_OF_TARGET",
                        "CONFLICTING_CHANGE",
                        "EXPECT_WITHOUT_SET",
                        "REQUEST_ID_REUSED",
                        "MADE_EXCEEDS_ATTEMPTED",
                        "ATTACKS_EXCEED_ATTEMPTS",
                        "HITS_EXCEED_AT_BATS",
                        "EXTRA_BASE_HITS_EXCEED_HITS",
                        "EARNED_RUNS_EXCEED_RUNS",
                        "MORE_THAN_ONE_DECISION",
                        "FUMBLES_LOST_EXCEED_FUMBLES",
                        "RECEPTIONS_EXCEED_TARGETS");
        assertThat(values("NotFoundSubject")).containsExactly("GAME");
        assertThat(values("NotAllowedReason")).containsExactly("ROLE_REQUIRED");
        assertThat(values("ReadOnlySubject")).containsExactly("GAME");
    }

    static Stream<Arguments> enums() {
        return Stream.of(
                arguments("ViolationCode", ViolationCode.values()),
                arguments("NotFoundSubject", NotFoundSubject.values()),
                arguments("NotAllowedReason", NotAllowedReason.values()),
                arguments("ReadOnlySubject", ReadOnlySubject.values()));
    }

    @ParameterizedTest
    @MethodSource("enums")
    void sharedErrorEnums_areTheSameInJava(String name, Enum<?>[] constants) {
        assertThat(Arrays.stream(constants).map(Enum::name)).containsExactlyInAnyOrderElementsOf(values(name));
    }

    private Map<String, String> fields(String typeName) {
        return type(typeName).getFieldDefinitions().stream()
                .collect(Collectors.toMap(
                        field -> field.getName(), field -> GraphQLTypeUtil.simplePrint(field.getType())));
    }

    private GraphQLObjectType type(String name) {
        GraphQLObjectType type = graphQlSource.schema().getObjectType(name);
        assertThat(type).as(name).isNotNull();
        return type;
    }

    private List<String> values(String enumName) {
        GraphQLEnumType type = (GraphQLEnumType) graphQlSource.schema().getType(enumName);
        assertThat(type).as(enumName).isNotNull();
        assertThat(type.getValues())
                .as("documented values of %s", enumName)
                .filteredOn(value -> !enumName.endsWith("Subject"))
                .extracting(GraphQLEnumValueDefinition::getDescription)
                .doesNotContainNull();
        return type.getValues().stream()
                .map(GraphQLEnumValueDefinition::getName)
                .toList();
    }
}

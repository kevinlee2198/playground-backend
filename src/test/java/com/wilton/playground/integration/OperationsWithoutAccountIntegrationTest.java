package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import graphql.schema.GraphQLEnumType;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLInputObjectField;
import graphql.schema.GraphQLInputObjectType;
import graphql.schema.GraphQLList;
import graphql.schema.GraphQLNamedType;
import graphql.schema.GraphQLNonNull;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLScalarType;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLType;
import graphql.schema.GraphQLTypeUtil;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.execution.GraphQlSource;
import tools.jackson.databind.JsonNode;

@Tag("conventions")
class OperationsWithoutAccountIntegrationTest extends AbstractErrorIntegrationTest {

    private static final String PERSON = "operations-without-account";
    private static final List<String> FOR_WHOEVER_HAS_NO_ACCOUNT = List.of("myAccount", "openAccount");

    private static final String REQUEST_ID = "\"0b7c2a52-6c55-4a7e-9d5b-3f1f0f3a9c11\"";

    private static final Map<String, String> SCALARS = Map.ofEntries(
            Map.entry("ID", "\"1\""),
            Map.entry("String", "\"text\""),
            Map.entry("Boolean", "true"),
            Map.entry("Int", "1"),
            Map.entry("PositiveInt", "1"),
            Map.entry("Long", "1"),
            Map.entry("Float", "1.0"),
            Map.entry("Date", "\"2026-01-01\""),
            Map.entry("DateTime", "\"2026-01-01T00:00:00Z\""),
            Map.entry("LocalDateTime", "\"2026-01-01T00:00:00\""),
            Map.entry("LocalTime", "\"10:00:00\""));

    private record Reply(JsonNode data, List<String> refusals) {}

    @Autowired
    private GraphQlSource graphQlSource;

    private GraphQLSchema schema;

    @BeforeEach
    void signIn() {
        schema = graphQlSource.schema();
        testerWithoutAccount(PERSON);
    }

    @Test
    void everyChange_isRefusedUntilTheyHaveAnAccount() {
        assertSoftly(softly -> documentsOf("mutation", schema.getMutationType())
                .filter(document -> isForAnybodyElse(document))
                .forEach(document -> softly.assertThat(
                                overHttp(postAs(PERSON, document)).refusals())
                        .as(document)
                        .containsExactly("UNAUTHORIZED")));
    }

    @Test
    void everyRead_answersThemAsAVisitor() {
        assertSoftly(softly -> documentsOf("query", schema.getQueryType())
                .filter(document -> isForAnybodyElse(document))
                .forEach(document -> {
                    Reply visitor = overHttp(post(document));
                    softly.assertThat(visitor.refusals())
                            .as("the arguments made up for %s are accepted", document)
                            .doesNotContain("BAD_REQUEST");
                    softly.assertThat(overHttp(postAs(PERSON, document)))
                            .as(document)
                            .isEqualTo(visitor);
                }));
    }

    @Test
    void everyOperationOverASocket_answersThemAsAVisitor() {
        assertSoftly(softly -> Stream.of(
                        documentsOf("query", schema.getQueryType()),
                        documentsOf("mutation", schema.getMutationType()),
                        documentsOf("subscription", schema.getSubscriptionType()))
                .flatMap(documents -> documents)
                .forEach(document -> softly.assertThat(overASocket(connectAs(PERSON), document))
                        .as(document)
                        .isEqualTo(overASocket(connect(), document))));
    }

    private static boolean isForAnybodyElse(String document) {
        return FOR_WHOEVER_HAS_NO_ACCOUNT.stream().noneMatch(document::contains);
    }

    private static Reply overHttp(Answer answer) {
        assertThat(answer.status()).as("%s", answer.body()).isEqualTo(200);
        return reply(answer.body());
    }

    private static Reply overASocket(GraphQlSocket socket, String document) {
        try (socket) {
            return reply(socket.ask(document).path("payload"));
        }
    }

    private static Reply reply(JsonNode answer) {
        return new Reply(
                answer.path("data"),
                answer.findValues("classification").stream()
                        .map(JsonNode::asString)
                        .toList());
    }

    private static Stream<String> documentsOf(String operation, GraphQLObjectType root) {
        List<GraphQLFieldDefinition> fields = root.getFieldDefinitions().stream()
                .filter(field -> !field.getName().toLowerCase().contains("probe"))
                .toList();
        assertThat(fields).isNotEmpty();
        return fields.stream().map(field -> operation + " { " + call(field) + " }");
    }

    private static String call(GraphQLFieldDefinition field) {
        String arguments = field.getArguments().stream()
                .filter(argument -> GraphQLTypeUtil.isNonNull(argument.getType()))
                .map(argument -> nameAndValue(field.getName(), argument.getName(), argument.getType()))
                .collect(Collectors.joining(", "));
        boolean isScalar = GraphQLTypeUtil.isLeaf(GraphQLTypeUtil.unwrapAll(field.getType()));
        return field.getName()
                + (arguments.isEmpty() ? "" : "(" + arguments + ")")
                + (isScalar ? "" : " { __typename }");
    }

    private static String nameAndValue(String owner, String name, GraphQLType type) {
        boolean isChosenByTheClient = name.equals("requestId") && !owner.endsWith("FollowRequestInput");
        return name + ": " + (isChosenByTheClient ? REQUEST_ID : valueOf(type));
    }

    private static String valueOf(GraphQLType type) {
        return switch (type) {
            case GraphQLNonNull nonNull -> valueOf(nonNull.getWrappedType());
            case GraphQLList list -> "[%1$s, %1$s]".formatted(valueOf(list.getWrappedType()));
            case GraphQLEnumType values -> values.getValues().getFirst().getName();
            case GraphQLInputObjectType input ->
                fieldsToFill(input)
                        .map(field -> nameAndValue(input.getName(), field.getName(), field.getType()))
                        .collect(Collectors.joining(", ", "{ ", " }"));
            case GraphQLScalarType scalar -> SCALARS.get(scalar.getName());
            default -> throw new IllegalStateException(((GraphQLNamedType) type).getName());
        };
    }

    private static Stream<GraphQLInputObjectField> fieldsToFill(GraphQLInputObjectType input) {
        return input.isOneOf()
                ? input.getFieldDefinitions().stream().limit(1)
                : input.getFieldDefinitions().stream()
                        .filter(field -> GraphQLTypeUtil.isNonNull(field.getType())
                                || field.getName().equals("gameIds"));
    }
}

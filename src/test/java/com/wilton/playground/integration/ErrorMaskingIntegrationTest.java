package com.wilton.playground.integration;

import static com.wilton.playground.integration.errors.ProbeConfiguration.MARKER;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

class ErrorMaskingIntegrationTest extends AbstractErrorIntegrationTest {

    private static final List<List<String>> FAILURES = List.of(
            List.of("ACCESS_DENIED", "FORBIDDEN"),
            List.of("BROKEN_CONSTRAINT", "BAD_REQUEST"),
            List.of("ILLEGAL_ARGUMENT", "BAD_REQUEST"),
            List.of("ILLEGAL_STATE", "INTERNAL_ERROR"),
            List.of("NOT_FOUND", "NOT_FOUND"));

    @AfterEach
    void noTextOfAnExceptionIsInTheLog(CapturedOutput output) {
        assertThat(output.getAll()).doesNotContain(MARKER);
    }

    private static Stream<Arguments> failures() {
        return FAILURES.stream().map(failure -> Arguments.of(failure.getFirst(), failure.getLast()));
    }

    private static Stream<Arguments> failingFields() {
        return Stream.of(
                        List.of("mutation { probe(failure: %s) { __typename } }", "probe"),
                        List.of("{ failingProbe(failure: %s) { id } }", "failingProbe"),
                        List.of("{ probe(failure: %s) { id nested } }", "probe,nested"))
                .flatMap(field -> FAILURES.stream()
                        .map(failure -> Arguments.of(
                                field.getFirst().formatted(failure.getFirst()), field.getLast(), failure.getLast())));
    }

    @ParameterizedTest
    @MethodSource("failingFields")
    void aFailingField_answersTheFixedText(String document, String path, String classification) {
        JsonNode body = postSignedIn(document).body();

        JsonNode error = onlyError(body.path("errors"));
        assertGeneralError(error, classification);
        assertThat(error.path("path").valueStream().map(JsonNode::asString)).containsExactly(path.split(","));
        assertThat(error.path("locations")).hasSize(1);
        assertThat(body.toString()).doesNotContain(MARKER);
    }

    @ParameterizedTest
    @MethodSource("failures")
    void aBatchLoadersFailure_keepsItsClassification(String failure, String classification) {
        JsonNode body =
                post("{ probe(failure: %s) { id batched } }".formatted(failure)).body();

        assertGeneralError(onlyError(body.path("errors")), classification);
        assertThat(body.path("data").path("probe").path("id").asString()).isEqualTo("1");
        assertThat(body.toString()).doesNotContain(MARKER);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{ secretField }",
                "{ probe(secretField",
                "query($secretField: Int!) { me { id } }",
                "{ probe(failure: secretField) { id } }"
            })
    void aRefusedRequest_answers400WithoutData(String document, CapturedOutput output) {
        Answer answer = post(document);

        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.body().has("data")).isFalse();
        assertGeneralError(onlyError(answer.body().path("errors")), "BAD_REQUEST");
        assertThat(answer.body().toString()).doesNotContain("secretField", "Int");
        assertThat(output.getAll()).doesNotContain("secretField");
    }

    private static Stream<Arguments> malformedDates() {
        return Stream.of(
                Arguments.of("{ games(input: { startAfter: \"callersDate\" }) { edges { cursor } } }", Map.of()),
                Arguments.of("{ games(input: { startAfter: [\"callersDate\"] }) { edges { cursor } } }", Map.of()),
                Arguments.of(
                        "query($after: DateTime) { games(input: { startAfter: $after }) { edges { cursor } } }",
                        Map.of("after", "callersDate")),
                Arguments.of(
                        "mutation { updateAthleticProfile(input: { birthDate: \"callersDate\" }) { __typename } }",
                        Map.of()),
                Arguments.of(
                        "mutation($day: Date) { updateAthleticProfile(input: { birthDate: $day }) { __typename } }",
                        Map.of("day", "callersDate")));
    }

    @ParameterizedTest
    @MethodSource("malformedDates")
    void aMalformedDate_answers400_andIsNotLogged(
            String document, Map<String, Object> variables, CapturedOutput output) {
        Answer answer = post(document, variables);

        assertThat(answer.status()).isEqualTo(400);
        assertGeneralError(onlyError(answer.body().path("errors")), "BAD_REQUEST");
        assertThat(answer.body().toString()).doesNotContain("callersDate");
        assertThat(output.getAll()).doesNotContain("callersDate", " ERROR ");
    }

    @ParameterizedTest
    @CsvSource({
        "{ failingProbe(failure: ILLEGAL_STATE) { id } }, Query.failingProbe",
        "{ probe(failure: ILLEGAL_STATE) { batched } }, Probe.batched"
    })
    void anUnexpectedFailure_isLoggedByFieldClassAndFrames(String document, String place, CapturedOutput output) {
        JsonNode error = onlyError(post(document).body().path("errors"));

        assertLoggedOnce(output, "ERROR", place, error, "java.lang.IllegalStateException\n\tat ");
    }

    @Test
    void anArgumentOurOwnCodeRefuses_isLoggedAsAWarning_byFieldClassAndFrames(CapturedOutput output) {
        JsonNode error = onlyError(post("{ failingProbe(failure: ILLEGAL_ARGUMENT) { id } }")
                .body()
                .path("errors"));

        assertGeneralError(error, "BAD_REQUEST");
        assertLoggedOnce(output, "WARN", "Query.failingProbe", error, "java.lang.IllegalArgumentException\n\tat ");
    }

    @Test
    void aBrokenConstraint_isLoggedWithItsNameAndState(CapturedOutput output) {
        post("{ failingProbe(failure: BROKEN_CONSTRAINT) { id } }");

        assertThat(output.getAll()).contains("(constraint playground_user_keycloak_sub_uq)\n", "(SQL state 23505)\n");
    }

    @Test
    void aVariableThatIsNullWhereADefaultStands_isABadRequest_andNoFault(CapturedOutput output) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("failure", null);

        JsonNode error =
                onlyError(post("query($failure: ProbeFailure = NONE) { probe(failure: $failure) { id } }", variables)
                        .body()
                        .path("errors"));

        assertGeneralError(error, "BAD_REQUEST");
        assertThat(error.path("path").valueStream().map(JsonNode::asString)).containsExactly("probe");
        assertThat(error.path("locations")).hasSize(1);
        assertThat(output.getAll()).doesNotContain(" ERROR ", "Failure at ");
    }

    @Test
    void aFaultWhoseFieldCannotBeFound_isStillMaskedAndLogged(CapturedOutput output) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("failure", null);

        Answer answer = post("""
                query($failure: ProbeFailure = NONE) {
                  refused: probe(failure: $failure) { id }
                  callersAlias: probe(failure: NONE) { id number }
                }
                """, variables);

        assertThat(answer.status()).isEqualTo(200);
        assertThat(answer.body().at("/data/callersAlias/id").asString()).isEqualTo("1");
        JsonNode errors = answer.body().path("errors");
        assertThat(errors).hasSize(2);
        assertGeneralError(errors.get(0), "BAD_REQUEST");
        assertGeneralError(errors.get(1), "INTERNAL_ERROR");
        assertLoggedOnce(
                output, "ERROR", "an unknown field", errors.get(1), "graphql.schema.CoercingSerializeException\n");
        assertThat(output.getAll()).doesNotContain("callersAlias", "coerced Null");
    }

    @Test
    void anUnexpectedFailureOfAStream_isLoggedUnderTheReferenceOfItsOperation(CapturedOutput output) {
        try (GraphQlSocket socket = connect()) {
            JsonNode error =
                    onlyError(socket.ask(events("ILLEGAL_STATE", "SUBSCRIBE")).path("payload"));

            assertThat(output.getAll())
                    .contains("reference " + referenceOf(error) + "\njava.lang.IllegalStateException\n\tat ");
        }
    }

    @Test
    void introspectionBeyondTheLimit_isABadRequest() {
        Answer answer = post("{ first: __schema { queryType { name } } second: __schema { queryType { name } } }");

        assertGeneralError(onlyError(answer.body().path("errors")), "BAD_REQUEST");
    }

    @Test
    void anAnswerThatIsNoMemberOfItsUnion_isAnInternalError_loggedByItsField(CapturedOutput output) {
        JsonNode body = postSignedIn("mutation { callersAlias: probeOutsideItsUnion { __typename } }")
                .body();

        assertThat(body.toString()).doesNotContain("ProbeRefusal", "ProbeResult");
        assertInternalErrorIsLogged(
                body, output, "Mutation.probeOutsideItsUnion", "graphql.execution.UnresolvedTypeException\n\tat ");
        assertThat(output.getAll()).doesNotContain("ProbeRefusal");
    }

    @ParameterizedTest
    @CsvSource({
        "required, graphql.execution.NonNullableFieldWasNullError",
        "number, graphql.schema.CoercingSerializeException",
        "labels, graphql.TypeMismatchError"
    })
    void aValueThatDoesNotFitItsField_isAnInternalError_loggedByItsField(
            String field, String failure, CapturedOutput output) {
        String document = """
                query callersOperation($callersVariable: String) { probe(failure: NONE) { ...callersFragment } }
                fragment callersFragment on Probe {
                  callersAlias: %s(argument: "callersArgument", variable: $callersVariable)
                }
                """.formatted(field);

        JsonNode body =
                post(document, Map.of("callersVariable", "callersValue")).body();

        assertThat(body.toString()).doesNotContain("Probe", "wasn't", MARKER);
        assertInternalErrorIsLogged(body, output, "Probe." + field, failure + "\n");
    }

    @ParameterizedTest
    @CsvSource({
        "ACCESS_DENIED, FORBIDDEN",
        "ILLEGAL_ARGUMENT, BAD_REQUEST",
        "ILLEGAL_STATE, INTERNAL_ERROR",
        "NOT_FOUND, NOT_FOUND"
    })
    void aSubscriptionThatFails_endsWithTheFixedText(String failure, String classification) {
        try (GraphQlSocket socket = connect()) {
            JsonNode message = socket.ask(events(failure, "SUBSCRIBE"));

            assertThat(message.path("type").asString()).isEqualTo("error");
            assertGeneralError(onlyError(message.path("payload")), classification);
            assertThat(message.toString()).doesNotContain(MARKER);
        }
    }

    @ParameterizedTest
    @CsvSource({"ILLEGAL_ARGUMENT, BAD_REQUEST", "ILLEGAL_STATE, INTERNAL_ERROR"})
    void oneEventThatFails_isMasked_andTheStreamGoesOn(String failure, String classification) {
        try (GraphQlSocket socket = connect()) {
            JsonNode failed = socket.ask(events(failure, "EVENT"));
            JsonNode fine = socket.next();

            assertThat(failed.path("type").asString()).isEqualTo("next");
            assertGeneralError(onlyError(failed.path("payload").path("errors")), classification);
            assertThat(failed.toString()).doesNotContain(MARKER);
            assertThat(fine.path("payload").has("errors")).isFalse();
            assertThat(fine.at("/payload/data/probeEvents/nested").asString()).isEqualTo("fine");
            assertThat(socket.next().path("type").asString()).isEqualTo("complete");
        }
    }

    @ParameterizedTest
    @CsvSource({"ILLEGAL_ARGUMENT, BAD_REQUEST", "ILLEGAL_STATE, INTERNAL_ERROR"})
    void aStreamThatFailsLater_endsWithTheFixedText(String failure, String classification) {
        try (GraphQlSocket socket = connect()) {
            JsonNode end = Stream.iterate(socket.ask(events(failure, "END")), _ -> socket.next())
                    .dropWhile(message -> "next".equals(message.path("type").asString()))
                    .findFirst()
                    .orElseThrow();

            assertThat(end.path("type").asString()).isEqualTo("error");
            assertGeneralError(onlyError(end.path("payload")), classification);
            assertThat(end.toString()).doesNotContain(MARKER);
        }
    }

    private static String referenceOf(JsonNode error) {
        return error.path("extensions").path("reference").asString();
    }

    private static String events(String failure, String moment) {
        return "subscription { probeEvents(failure: %s, moment: %s) { id nested } }".formatted(failure, moment);
    }

    private static void assertInternalErrorIsLogged(
            JsonNode body, CapturedOutput output, String place, String failure) {
        JsonNode error = onlyError(body.path("errors"));
        assertGeneralError(error, "INTERNAL_ERROR");
        assertLoggedOnce(output, "ERROR", place, error, failure);
        assertThat(output.getAll())
                .doesNotContain(
                        "callersAlias",
                        "callersOperation",
                        "callersFragment",
                        "callersArgument",
                        "callersVariable",
                        "callersValue");
    }

    private static void assertLoggedOnce(
            CapturedOutput output, String level, String place, JsonNode error, String failure) {
        String entry = "Failure at " + place + ", reference " + referenceOf(error);
        assertThat(output.getAll()).contains(entry + "\n" + failure);
        assertThat(output.getAll().lines())
                .filteredOn(line -> line.contains("Failure at "))
                .singleElement()
                .asString()
                .contains(" " + level + " ")
                .endsWith(entry);
    }
}

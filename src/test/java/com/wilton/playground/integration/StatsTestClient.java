package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.exception.InputViolation;
import com.wilton.playground.common.shared.ViolationCode;
import com.wilton.playground.statistic.service.dto.StatsChange;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

final class StatsTestClient {

    static final String SAVED = "SaveBasketballStatsResponse";
    static final String REFUSED = "NotAllowedError";

    static final Map<String, Object> GAME_NOT_ALLOWED = Map.of(
            "__typename", "NotAllowedError", "message", "The caller may not do this.", "reason", "ROLE_REQUIRED");
    static final Map<String, Object> GAME_READ_ONLY = Map.of(
            "__typename",
            "ReadOnlyError",
            "message",
            "Read-only: the target, or something it belongs to, is archived or closed.",
            "readOnly",
            "GAME");

    private static final String ANSWER = """
            __typename
            ... on Error { message }
            ... on InputViolationsError { violations { path code min max } }
            ... on NotFoundError { notFound: subject ids }
            ... on NotAllowedError { reason }
            ... on ReadOnlyError { readOnly: subject }
            """;

    private StatsTestClient() {}

    static GraphQlTester.Response save(
            HttpGraphQlTester tester, StatsMutation mutation, Object gameId, String selection, String... rows) {
        return saveAgain(tester, mutation, UUID.randomUUID(), gameId, selection, rows);
    }

    static GraphQlTester.Response saveAgain(
            HttpGraphQlTester tester,
            StatsMutation mutation,
            UUID requestId,
            Object gameId,
            String selection,
            String... rows) {
        return tester.document("mutation { %s { %s ... on %s { stats { %s } refused { userId field } } } }"
                        .formatted(call(mutation, requestId, gameId, rows), ANSWER, mutation.responseType(), selection))
                .execute();
    }

    static String call(StatsMutation mutation, Object gameId, String... rows) {
        return call(mutation, UUID.randomUUID(), gameId, rows);
    }

    private static String call(StatsMutation mutation, UUID requestId, Object gameId, String... rows) {
        return "%s(input: { gameId: %s, requestId: \"%s\", stats: [%s] })"
                .formatted(mutation.field(), gameId, requestId, String.join(", ", rows));
    }

    static String row(Object userId, String values) {
        return "{ userId: %s, set: { %s } }".formatted(userId, values);
    }

    static String incremented(Object userId, String field, int by) {
        return "{ userId: %s, increments: [{ field: %s, by: %d }] }".formatted(userId, field, by);
    }

    static String expecting(Object userId, String values, String expected) {
        return "{ userId: %s, set: { %s }, expect: { %s } }".formatted(userId, values, expected);
    }

    static StatsChange change(Long userId, String field, Object value) {
        return new StatsChange(userId, Map.of(field, value), List.of(), Map.of());
    }

    static GraphQlTester.Response saveAssists(HttpGraphQlTester tester, Long userId, Object gameId, int assists) {
        return save(tester, StatsMutation.BASKETBALL, gameId, "id assists", row(userId, "assists: " + assists));
    }

    static void assertAssistsSaved(GraphQlTester.Response response, int assists) {
        response.path("saveBasketballStats.stats[*].assists")
                .entityList(Integer.class)
                .containsExactly(assists);
    }

    static Map<String, Object> answer(GraphQlTester.Response response, StatsMutation mutation) {
        return response.path(mutation.field())
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    static Map<String, Object> violations(InputViolation... violations) {
        return Map.of(
                "__typename",
                "InputViolationsError",
                "message",
                "The input breaks one or more rules. Nothing was saved.",
                "violations",
                Arrays.stream(violations).map(StatsTestClient::asAnswered).toList());
    }

    private static Map<String, Object> asAnswered(InputViolation violation) {
        Map<String, Object> answered = new HashMap<>();
        answered.put("path", violation.path());
        answered.put("code", violation.code().name());
        answered.put("min", violation.min());
        answered.put("max", violation.max());
        return answered;
    }

    static InputViolation violation(ViolationCode code, String... path) {
        return new InputViolation(List.of(path), code);
    }

    static Map<String, Object> gameNotFound(Object gameId) {
        return Map.of(
                "__typename",
                "NotFoundError",
                "message",
                "Not found, or not visible to the caller.",
                "notFound",
                "GAME",
                "ids",
                List.of(String.valueOf(gameId)));
    }

    static void assertViolations(
            GraphQlTester.Response response, StatsMutation mutation, InputViolation... violations) {
        assertThat(answer(response, mutation)).isEqualTo(violations(violations));
    }

    static void assertRefused(GraphQlTester.Response response) {
        response.path("*.__typename").entityList(String.class).containsExactly(REFUSED);
    }

    static String outcome(GraphQlTester.Response response) {
        return response.path("saveBasketballStats.__typename")
                .entity(String.class)
                .get();
    }
}

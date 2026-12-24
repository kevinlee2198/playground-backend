package com.wilton.playground.integration;

import com.wilton.playground.statistic.service.dto.StatsChange;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

final class StatsTestClient {

    static final String SAVED = "SaveBasketballStatsResponse";
    static final String REFUSED = "RefusedError";

    static final Map<String, Object> REFUSAL = Map.of("__typename", REFUSED, "message", "This can't be done now");

    private static final String ANSWER = """
            __typename
            ... on Error { message }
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

    static void assertRefused(GraphQlTester.Response response) {
        response.path("*.__typename").entityList(String.class).containsExactly(REFUSED);
    }

    static String outcome(GraphQlTester.Response response) {
        return response.path("saveBasketballStats.__typename")
                .entity(String.class)
                .get();
    }
}

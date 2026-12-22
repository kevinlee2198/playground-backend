package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

final class StatsTestClient {

    static final String SAVED = "SaveBasketballStatsBulkResponse";
    static final String REFUSED = "FORBIDDEN";

    private StatsTestClient() {}

    static GraphQlTester.Response save(
            HttpGraphQlTester tester, StatsMutation mutation, String gameId, String selection, String... rows) {
        return tester.document("""
                        mutation {
                          %s(input: { gameId: %s, %s: [%s] }) {
                            __typename
                            ... on %s { %s { %s } }
                            ... on InvalidInputError { code field message }
                          }
                        }
                        """.formatted(
                                mutation.field(),
                                gameId,
                                mutation.rows(),
                                String.join(", ", rows),
                                mutation.responseType(),
                                mutation.rows(),
                                selection))
                .execute();
    }

    static String row(Object userId, String values) {
        return "{ userId: %s, %s }".formatted(userId, values);
    }

    static GraphQlTester.Response saveAssists(HttpGraphQlTester tester, Long userId, String gameId, int assists) {
        return save(tester, StatsMutation.BASKETBALL, gameId, "id assists", row(userId, "assists: " + assists));
    }

    static void assertAssistsSaved(GraphQlTester.Response response, int assists) {
        response.path("saveBasketballStatsBulk.stats[*].assists")
                .entityList(Integer.class)
                .containsExactly(assists);
    }

    static void assertInputRefused(GraphQlTester.Response response, StatsMutation mutation, String code, String field) {
        response.path(mutation.field())
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .satisfies(answer -> assertThat(answer)
                        .containsAllEntriesOf(Map.of("__typename", "InvalidInputError", "code", code, "field", field)));
    }

    static void assertRefused(GraphQlTester.Response response) {
        response.errors()
                .expect(error -> REFUSED.equals(error.getExtensions().get("classification")))
                .verify();
    }

    static String outcome(GraphQlTester.Response response) {
        List<ResponseError> errors = new ArrayList<>();
        response.errors().satisfy(errors::addAll);
        if (!errors.isEmpty()) {
            return String.valueOf(errors.getFirst().getExtensions().get("classification"));
        }
        return response.path("saveBasketballStatsBulk.__typename")
                .entity(String.class)
                .get();
    }
}

package com.wilton.playground.integration;

import java.util.ArrayList;
import java.util.List;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

final class StatsTestClient {

    static final String SAVED = "SaveBasketballStatsBulkResponse";
    static final String REFUSED = "FORBIDDEN";

    private StatsTestClient() {}

    static GraphQlTester.Response saveAssists(HttpGraphQlTester tester, Long userId, String gameId, int assists) {
        return tester.document("""
                        mutation {
                          saveBasketballStatsBulk(input: { gameId: %s, stats: [{ userId: %d, assists: %d }] }) {
                            __typename
                            ... on SaveBasketballStatsBulkResponse { stats { id assists } }
                          }
                        }
                        """.formatted(gameId, userId, assists)).execute();
    }

    static void assertAssistsSaved(GraphQlTester.Response response, int assists) {
        response.path("saveBasketballStatsBulk.stats[*].assists")
                .entityList(Integer.class)
                .containsExactly(assists);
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

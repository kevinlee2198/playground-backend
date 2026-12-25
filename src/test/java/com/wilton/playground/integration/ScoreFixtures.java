package com.wilton.playground.integration;

import com.wilton.playground.integration.AbstractGameRecordingIntegrationTest.Sides;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

final class ScoreFixtures {

    private ScoreFixtures() {}

    static String savePoints(HttpGraphQlTester tester, String gameId, String sideA, int a, String sideB, int b) {
        return save(tester, gameId, sideA, "{ points: %d }".formatted(a), sideB, "{ points: %d }".formatted(b));
    }

    static String save(
            HttpGraphQlTester tester, String gameId, String sideA, String scoreA, String sideB, String scoreB) {
        Sides sides = new Sides(gameId, Long.valueOf(sideA), Long.valueOf(sideB));
        String call = AbstractGameRecordingIntegrationTest.saveGameScore(sides, scoreA, scoreB);
        return tester.document("mutation { " + call + " { __typename } }")
                .execute()
                .path("saveGameScore.__typename")
                .entity(String.class)
                .get();
    }
}

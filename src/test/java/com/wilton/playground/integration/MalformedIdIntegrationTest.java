package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Named.named;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.client.SubscriptionErrorException;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import reactor.test.StepVerifier;

@ExtendWith(OutputCaptureExtension.class)
class MalformedIdIntegrationTest extends AbstractIntegrationTest {

    private static final String MALFORMED_ID = "not-a-number";
    private static final String ADVICE_LOGGER = "com.wilton.playground.configuration.api.exception";
    private static final String USER_ID = "malformed-id-user";

    @Autowired
    private LoggingSystem loggingSystem;

    private HttpGraphQlTester user;

    static Stream<Named<String>> malformedIds() {
        return Stream.of(
                named("not a number", MALFORMED_ID),
                named("empty", ""),
                named("padded", " 8675309 "),
                named("inner space", "8675 309"),
                named("hex", "0x86753"),
                named("hash hex", "#86753"),
                named("negative", "-8675309"),
                named("plus sign", "+8675309"),
                named("non-ASCII digits", "٨٦٧٥٣٠٩"),
                named("beyond Long", "86753098675309867530"));
    }

    @BeforeEach
    void setUp() {
        loggingSystem.setLogLevel(ADVICE_LOGGER, LogLevel.DEBUG);
        user = authenticatedTester(USER_ID);
        provisionUser(user);
    }

    @AfterEach
    void restoreLogLevel() {
        loggingSystem.setLogLevel(ADVICE_LOGGER, null);
    }

    @ParameterizedTest
    @MethodSource("malformedIds")
    void idInsideQueryInputObject_answersBadRequest_andIsNotLogged(String id, CapturedOutput output) {
        int logStart = output.getAll().length();

        HttpGraphQlTester.Response response = user.document("""
                        query { user(input: { id: "%s" }) { id } }
                        """.formatted(id)).execute();

        assertRejectedWithoutTheValue(response, "user", "$.id", id, output, logStart);
        response.path("user").valueIsNull();
    }

    @ParameterizedTest
    @MethodSource("malformedIds")
    void idInsideFilterInputObject_answersBadRequest_andIsNotLogged(String id, CapturedOutput output) {
        createPublicBasketballGameAndGetId(user);
        int logStart = output.getAll().length();

        HttpGraphQlTester.Response response = user.document("""
                        query { games(input: { userId: "%s" }) { edges { node { id } } } }
                        """.formatted(id)).execute();

        assertRejectedWithoutTheValue(response, "games", "$.userId", id, output, logStart);
        response.path("games.edges").entityList(Object.class).hasSize(0);
    }

    @ParameterizedTest
    @MethodSource("malformedIds")
    void idInsideMutationInputObject_answersBadRequest_andIsNotLogged(String id, CapturedOutput output) {
        int logStart = output.getAll().length();

        HttpGraphQlTester.Response response = user.document("""
                        mutation {
                          removeUserFromTeamInstance(input: { teamInstanceId: "1", userId: "%s" }) { __typename }
                        }
                        """.formatted(id)).execute();

        assertRejectedWithoutTheValue(response, "removeUserFromTeamInstance", "$.userId", id, output, logStart);
        response.path("removeUserFromTeamInstance").pathDoesNotExist();
    }

    @ParameterizedTest
    @MethodSource("malformedIds")
    void bareIdArgument_answersBadRequest_andIsNotLogged(String id, CapturedOutput output) {
        int logStart = output.getAll().length();

        HttpGraphQlTester.Response response = user.document("""
                        query { game(id: "%s") { id } }
                        """.formatted(id)).execute();

        assertRejectedWithoutTheValue(response, "game", "$", id, output, logStart);
        response.path("game").valueIsNull();
    }

    @ParameterizedTest
    @MethodSource("malformedIds")
    void idInsideListInInputObject_answersBadRequest_leavesValidIdsUnread_andIsNotLogged(
            String id, CapturedOutput output) {
        HttpGraphQlTester follower = authenticatedTester("malformed-id-follower");
        followUser(follower, getCurrentUserId(user));
        awaitNotificationCount(user, 1);
        String notificationId = user.document("query { notifications(first: 1) { edges { node { id } } } }")
                .execute()
                .path("notifications.edges[0].node.id")
                .entity(String.class)
                .get();
        int logStart = output.getAll().length();

        HttpGraphQlTester.Response response =
                user.document("""
                        mutation {
                          readNotifications(input: { ids: ["%s", "%s"] }) { __typename }
                        }
                        """.formatted(notificationId, id)).execute();

        assertRejectedWithoutTheValue(response, "readNotifications", "$.ids[1]", id, output, logStart);
        response.path("readNotifications").pathDoesNotExist();
        user.document("query { notifications(first: 1) { edges { node { isRead } } } }")
                .execute()
                .path("notifications.edges[0].node.isRead")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    @Test
    void twoMalformedIdsInAList_answerOneBadRequestNamingBoth_andAreNotLogged(CapturedOutput output) {
        int logStart = output.getAll().length();

        HttpGraphQlTester.Response response =
                user.document("""
                        mutation {
                          readNotifications(input: { ids: ["%1$s", "%1$s-2"] }) { __typename }
                        }
                        """.formatted(MALFORMED_ID)).execute();

        assertRejectedWithoutTheValue(
                response, "readNotifications", "$.ids[0], $.ids[1]", MALFORMED_ID, output, logStart);
        response.path("readNotifications").pathDoesNotExist();
    }

    @ParameterizedTest
    @MethodSource("malformedIds")
    void subscriptionIdArgument_answersBadRequest_andIsNotLogged(String id, CapturedOutput output) {
        int logStart = output.getAll().length();

        StepVerifier.create(authenticatedWsTester(USER_ID)
                        .document("""
                                subscription { gameEvents(gameId: "%s") { __typename } }
                                """.formatted(id))
                        .executeSubscription()
                        .toFlux("gameEvents", Object.class))
                .expectErrorSatisfies(ex -> assertThat(ex)
                        .isInstanceOfSatisfying(
                                SubscriptionErrorException.class,
                                error -> assertBadRequest(error.getErrors(), "gameEvents")))
                .verify(Duration.ofSeconds(10));
        assertLoggedWithoutTheValue(output, logStart, "gameEvents", "$", id);
    }

    @Test
    void idWithLeadingZeros_readsAsTheSameDecimalId() {
        String gameId = createPublicBasketballGameAndGetId(user);

        user.document("""
                        query { game(id: "00%s") { id } }
                        """.formatted(gameId))
                .execute()
                .path("game.id")
                .entity(String.class)
                .isEqualTo(gameId);
    }

    @Test
    void nullOrOmittedFilterId_leavesTheFilterOff() {
        String gameId = createPublicBasketballGameAndGetId(user);

        for (String input : List.of("{ userId: null }", "{}")) {
            user.document("""
                            query { games(input: %s) { edges { node { id } } } }
                            """.formatted(input))
                    .execute()
                    .path("games.edges[*].node.id")
                    .entityList(String.class)
                    .contains(gameId);
        }
    }

    @Test
    void rosterIds_omittedLeaveTheRoster_emptyIdIsRejected_nullClearsTheRoster(CapturedOutput output) {
        String gameId = createPublicBasketballGameAndGetId(user);
        String userId = String.valueOf(getCurrentUserId(user));
        String teamId = user.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: {
                            requestId: "%s", gameId: %s, name: "Home", userIds: [%s]
                          } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId, userId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();

        updateTeam(teamId, "name: \"Renamed\"").containsExactly(userId);

        int logStart = output.getAll().length();
        HttpGraphQlTester.Response rejected =
                user.document(updateTeamDocument(teamId, "userIds: [\"\"]")).execute();
        assertRejectedWithoutTheValue(
                rejected, "updateGameParticipant", "$.teamInstance.userIds[0]", "", output, logStart);
        rosterOf(gameId).containsExactly(userId);

        updateTeam(teamId, "userIds: null").hasSize(0);
    }

    private HttpGraphQlTester.EntityList<String> rosterOf(String gameId) {
        return user.document("""
                        query { game(id: %s) { participants(first: 10) { edges { node {
                          ... on TeamInstance { roster { ... on User { id } } }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[0].node.roster[*].id")
                .entityList(String.class);
    }

    private HttpGraphQlTester.EntityList<String> updateTeam(String teamId, String change) {
        return user.document(updateTeamDocument(teamId, change))
                .execute()
                .path("updateGameParticipant.participant.roster[*].id")
                .entityList(String.class);
    }

    private static String updateTeamDocument(String teamId, String change) {
        return """
                mutation {
                  updateGameParticipant(input: { teamInstance: { id: %s, %s } }) {
                    ... on UpdateGameParticipantResponse {
                      participant { ... on TeamInstance { roster { ... on User { id } } } }
                    }
                  }
                }
                """.formatted(teamId, change);
    }

    private static void assertRejectedWithoutTheValue(
            HttpGraphQlTester.Response response,
            String field,
            String fieldPath,
            String value,
            CapturedOutput output,
            int logStart) {
        SoftAssertions.assertSoftly(softly -> {
            softly.check(() -> response.errors().satisfy(errors -> assertBadRequest(errors, field)));
            softly.check(() -> assertLoggedWithoutTheValue(output, logStart, field, fieldPath, value));
        });
    }

    private static void assertBadRequest(List<ResponseError> errors, String field) {
        assertThat(errors).allSatisfy(error -> assertThat(error.getParsedPath()).containsExactly(field));
        assertThat(errors).singleElement().satisfies(error -> {
            assertThat(error.getExtensions())
                    .containsOnlyKeys("classification", "reference")
                    .containsEntry("classification", "BAD_REQUEST");
            assertThat(error.getMessage()).isEqualTo("Request not accepted");
            assertThat(error.getLocations()).isNotEmpty();
        });
    }

    private static void assertLoggedWithoutTheValue(
            CapturedOutput output, int logStart, String field, String fieldPath, String value) {
        String log = output.getAll().substring(logStart);
        assertThat(log)
                .containsPattern(" DEBUG \\[[^\\n]*\\.GraphQLExceptionAdvice - "
                        + "Invalid argument value at (Query|Mutation|Subscription)"
                        + Pattern.quote("." + field + ": " + fieldPath));
        if (!value.isBlank()) {
            assertThat(log).doesNotContain(value.strip());
        }
    }
}

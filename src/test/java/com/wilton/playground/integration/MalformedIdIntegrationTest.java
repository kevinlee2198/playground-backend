package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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

    @Test
    void idInsideQueryInputObject_answersBadRequest_andIsNotLogged(CapturedOutput output) {
        int logStart = output.getAll().length();

        HttpGraphQlTester.Response response =
                user.document("""
                        query { user(input: { id: "%s" }) { id } }
                        """.formatted(MALFORMED_ID)).execute();

        assertRejectedWithoutTheValue(response, "user", "$.id", output, logStart);
        response.path("user").valueIsNull();
    }

    @Test
    void idInsideFilterInputObject_answersBadRequest_andIsNotLogged(CapturedOutput output) {
        int logStart = output.getAll().length();

        HttpGraphQlTester.Response response =
                user.document("""
                        query { games(input: { userId: "%s" }) { edges { node { id } } } }
                        """.formatted(MALFORMED_ID)).execute();

        assertRejectedWithoutTheValue(response, "games", "$.userId", output, logStart);
        response.path("games.edges").entityList(Object.class).hasSize(0);
    }

    @Test
    void idInsideMutationInputObject_answersBadRequest_andIsNotLogged(CapturedOutput output) {
        int logStart = output.getAll().length();

        HttpGraphQlTester.Response response =
                user.document("""
                        mutation {
                          removeUserFromTeamInstance(input: { teamInstanceId: "1", userId: "%s" }) { __typename }
                        }
                        """.formatted(MALFORMED_ID)).execute();

        assertRejectedWithoutTheValue(response, "removeUserFromTeamInstance", "$.userId", output, logStart);
        response.path("removeUserFromTeamInstance").pathDoesNotExist();
    }

    @Test
    void bareIdArgument_answersBadRequest_andIsNotLogged(CapturedOutput output) {
        int logStart = output.getAll().length();

        HttpGraphQlTester.Response response =
                user.document("""
                        query { game(id: "%s") { id } }
                        """.formatted(MALFORMED_ID)).execute();

        assertRejectedWithoutTheValue(response, "game", "$", output, logStart);
        response.path("game").valueIsNull();
    }

    @Test
    void idInsideListInInputObject_answersBadRequest_leavesValidIdsUnread_andIsNotLogged(CapturedOutput output) {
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
                        """.formatted(notificationId, MALFORMED_ID)).execute();

        assertRejectedWithoutTheValue(response, "readNotifications", "$.ids[1]", output, logStart);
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

        assertRejectedWithoutTheValue(response, "readNotifications", "$.ids[0], $.ids[1]", output, logStart);
        response.path("readNotifications").pathDoesNotExist();
    }

    @Test
    void subscriptionIdArgument_answersBadRequest_andIsNotLogged(CapturedOutput output) {
        int logStart = output.getAll().length();

        StepVerifier.create(authenticatedWsTester(USER_ID)
                        .document("""
                                subscription { gameEvents(gameId: "%s") { __typename } }
                                """.formatted(MALFORMED_ID))
                        .executeSubscription()
                        .toFlux("gameEvents", Object.class))
                .expectErrorSatisfies(ex -> assertThat(ex)
                        .isInstanceOfSatisfying(
                                SubscriptionErrorException.class,
                                error -> assertBadRequest(error.getErrors(), "gameEvents", "$")))
                .verify(Duration.ofSeconds(10));
        assertLoggedWithoutTheValue(output, logStart, "gameEvents", "$");
    }

    private static void assertRejectedWithoutTheValue(
            HttpGraphQlTester.Response response, String field, String fieldPath, CapturedOutput output, int logStart) {
        SoftAssertions.assertSoftly(softly -> {
            softly.check(() -> response.errors().satisfy(errors -> assertBadRequest(errors, field, fieldPath)));
            softly.check(() -> assertLoggedWithoutTheValue(output, logStart, field, fieldPath));
        });
    }

    private static void assertBadRequest(List<ResponseError> errors, String field, String fieldPath) {
        assertThat(errors).allSatisfy(error -> assertThat(error.getParsedPath()).containsExactly(field));
        assertThat(errors).singleElement().satisfies(error -> {
            assertThat(error.getExtensions()).isEqualTo(Map.of("classification", "BAD_REQUEST"));
            assertThat(error.getMessage()).isEqualTo("Invalid value for: " + fieldPath);
            assertThat(error.getLocations()).isNotEmpty();
        });
    }

    private static void assertLoggedWithoutTheValue(
            CapturedOutput output, int logStart, String field, String fieldPath) {
        assertThat(output.getAll().substring(logStart))
                .doesNotContain(MALFORMED_ID)
                .containsPattern(" DEBUG \\[[^\\n]*\\.GraphQLExceptionAdvice - "
                        + Pattern.quote("Invalid argument value at path /" + field + ": " + fieldPath));
    }
}

package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

class AnonymousCallerIntegrationTest extends AbstractErrorIntegrationTest {

    private static final String PROTECTED_MUTATION =
            "mutation { updateUser(input: { biography: \"x\" }) { __typename } }";
    private static final String PROTECTED_READ = "{ me { id } }";
    private static final String PROTECTED_CONNECTION = "{ notifications(first: 1) { edges { cursor } } }";
    private static final String PROTECTED_SUBSCRIPTION = "subscription { notificationEvents { __typename } }";

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @ValueSource(strings = {PROTECTED_MUTATION, PROTECTED_READ, PROTECTED_CONNECTION})
    void http_protectedField_asksForSignIn(String document) {
        assertGeneralError(onlyError(post(document).body().path("errors")), "UNAUTHORIZED");
    }

    @Test
    void http_protectedConnection_carriesAnEmptyListBesideTheError() {
        assertThat(post(PROTECTED_CONNECTION).body().at("/data/notifications/edges"))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {PROTECTED_MUTATION, PROTECTED_READ})
    void socket_protectedField_asksForSignIn(String document) {
        try (GraphQlSocket socket = connect()) {
            assertGeneralError(onlyError(socket.ask(document).at("/payload/errors")), "UNAUTHORIZED");
        }
    }

    @Test
    void socket_protectedSubscription_asksForSignIn() {
        assertThatSubscriptionIsRefused(PROTECTED_SUBSCRIPTION, "UNAUTHORIZED");
    }

    @Test
    void socket_followerOfAnAbsentGame_isNotAllowed() {
        assertThatSubscriptionIsRefused("subscription { gameEvents(gameId: 999999999) { __typename } }", "FORBIDDEN");
    }

    @Test
    void http_readerOfAPrivateGame_isNotAllowed() {
        String document = readOfAPrivateGame();

        assertGeneralError(onlyError(post(document).body().path("errors")), "FORBIDDEN");
    }

    @Test
    void http_signedInButDenied_isNotAllowed() {
        String document = readOfAPrivateGame();

        assertGeneralError(onlyError(postSignedIn(document).body().path("errors")), "FORBIDDEN");
    }

    @Test
    void aSignedOutVisitor_hasNothingOfTheirOwn_overHttpAndOverASocket() {
        var owner = authenticatedTester("anonymous-case-owner");
        String document = """
                {
                  game(id: %s) {
                    shareToken
                    viewerInvitation { id }
                    invitations(first: 5) { edges { cursor } }
                    viewerFollowingUsers { nodes { id } }
                    can(action: UPDATE)
                  }
                  user(input: { id: %s }) {
                    viewerFollowsUser
                    userFollowsViewer
                    viewerSentFollowRequest { id }
                    viewerReceivedFollowRequest { id }
                    can(action: SEND_MESSAGE)
                  }
                }
                """.formatted(createPublicBasketballGameAndGetId(owner), getCurrentUserId(owner));
        JsonNode nothing = json.readTree("""
                {
                  "game": {
                    "shareToken": null,
                    "viewerInvitation": null,
                    "invitations": { "edges": [] },
                    "viewerFollowingUsers": { "nodes": [] },
                    "can": false
                  },
                  "user": {
                    "viewerFollowsUser": null,
                    "userFollowsViewer": null,
                    "viewerSentFollowRequest": null,
                    "viewerReceivedFollowRequest": null,
                    "can": false
                  }
                }
                """);

        assertThat(post(document).body().path("data")).isEqualTo(nothing);
        try (GraphQlSocket socket = connect()) {
            assertThat(socket.ask(document).at("/payload/data")).isEqualTo(nothing);
        }
    }

    private String readOfAPrivateGame() {
        String gameId = createPublicBasketballGameAndGetId(authenticatedTester("anonymous-case-owner"));
        jdbc.update("update game set visibility = 'PRIVATE' where id = ?", Long.valueOf(gameId));
        return "{ game(id: %s) { id } }".formatted(gameId);
    }

    private void assertThatSubscriptionIsRefused(String document, String classification) {
        try (GraphQlSocket socket = connect()) {
            JsonNode refused = socket.ask(document);

            assertThat(refused.path("type").asString()).isEqualTo("error");
            assertGeneralError(onlyError(refused.path("payload")), classification);
        }
    }
}

package com.wilton.playground.integration;

import java.time.Duration;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class WebSocketSubscriptionIntegrationTest extends AbstractIntegrationTest {

    private static final Duration VERIFY_TIMEOUT = Duration.ofSeconds(10);

    /**
     * Time to allow the WebSocket handshake, {@code connection_init}, and subscription
     * registration to complete before triggering the server-side event.
     */
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;

    private static String gameEventsSubscription(String gameId) {
        return """
                subscription {
                  gameEvents(gameId: %s) {
                    __typename
                  }
                }
                """.formatted(gameId);
    }

    private void startGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          startGame(input: { id: %s }) {
                            ... on StartGameResponse { game { id } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("startGame.game.id")
                .hasValue();
    }

    @Nested
    class GameEvents {

        private static final String USER_ID = "ws-game-user1";

        @Test
        void gameEvents_receivesStartedEventOverWebSocket() throws InterruptedException {
            HttpGraphQlTester userHttp = authenticatedTester(USER_ID);
            provisionUser(userHttp);
            String gameId = createTennisSinglesGameAndGetId(userHttp);

            WebSocketGraphQlTester userWs = authenticatedWsTester(USER_ID);

            Flux<Object> flux = userWs.document(gameEventsSubscription(gameId))
                    .executeSubscription()
                    .toFlux("gameEvents", Object.class);

            StepVerifier verifier =
                    StepVerifier.create(flux).expectNextCount(1).thenCancel().verifyLater();

            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            startGame(userHttp, gameId);

            verifier.verify(VERIFY_TIMEOUT);
        }

        @Test
        void gameEvents_resolvesViewerGameRolePerSubscriber() throws InterruptedException {
            String ownerSub = "ws-game-role-owner";
            String strangerSub = "ws-game-role-stranger";
            HttpGraphQlTester ownerHttp = authenticatedTester(ownerSub);
            HttpGraphQlTester strangerHttp = authenticatedTester(strangerSub);
            provisionUser(ownerHttp);
            provisionUser(strangerHttp);
            String gameId = createTennisSinglesGameAndGetId(ownerHttp);

            String subscription = """
                    subscription {
                      gameEvents(gameId: %s) {
                        __typename
                        game { viewerGameRole }
                      }
                    }
                    """.formatted(gameId);
            StepVerifier ownerVerifier = StepVerifier.create(authenticatedWsTester(ownerSub)
                            .document(subscription)
                            .executeSubscription()
                            .toFlux())
                    .assertNext(response -> response.path("gameEvents.game.viewerGameRole")
                            .entity(String.class)
                            .isEqualTo("OWNER"))
                    .thenCancel()
                    .verifyLater();
            StepVerifier strangerVerifier = StepVerifier.create(authenticatedWsTester(strangerSub)
                            .document(subscription)
                            .executeSubscription()
                            .toFlux())
                    .assertNext(response ->
                            response.path("gameEvents.game.viewerGameRole").valueIsNull())
                    .thenCancel()
                    .verifyLater();

            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            startGame(ownerHttp, gameId);

            ownerVerifier.verify(VERIFY_TIMEOUT);
            strangerVerifier.verify(VERIFY_TIMEOUT);
        }
    }

    @Nested
    class NotificationEvents {

        private static final String USER1_ID = "ws-notif-user1";
        private static final String USER2_ID = "ws-notif-user2";

        @Test
        void notificationEvents_receivesNewFollowerEventOverWebSocket() throws InterruptedException {
            HttpGraphQlTester user1Http = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2Http = authenticatedTester(USER2_ID);
            provisionUser(user1Http);
            provisionUser(user2Http);
            Long user2InternalId = getCurrentUserId(user2Http);

            WebSocketGraphQlTester user2Ws = authenticatedWsTester(USER2_ID);

            Flux<Object> flux = user2Ws.document("""
                            subscription {
                              notificationEvents {
                                __typename
                              }
                            }
                            """).executeSubscription().toFlux("notificationEvents", Object.class);

            StepVerifier verifier =
                    StepVerifier.create(flux).expectNextCount(1).thenCancel().verifyLater();

            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            // user1 follows user2 -- triggers NewFollowerNotification for user2
            followUser(user1Http, user2InternalId);

            verifier.verify(VERIFY_TIMEOUT);
        }
    }

    @Nested
    class JwtExpiry {

        private static final String USER_ID = "ws-expiry-user1";

        @Test
        void webSocket_closedWhenTokenExpires() {
            HttpGraphQlTester userHttp = authenticatedTester(USER_ID);
            provisionUser(userHttp);
            String gameId = createTennisSinglesGameAndGetId(userHttp);

            WebSocketGraphQlTester wsTester = shortLivedWsTester(USER_ID, Duration.ofSeconds(2));

            Flux<Object> flux = wsTester.document(gameEventsSubscription(gameId))
                    .executeSubscription()
                    .toFlux("gameEvents", Object.class);

            // WebSocketExpiryScheduler fires CloseStatus 4403 (Forbidden) when the 2s JWT expires
            StepVerifier.create(flux).expectError().verify(VERIFY_TIMEOUT);
        }
    }

    @Nested
    class Authentication {

        @Test
        void unauthenticatedSubscription_rejected() {
            WebSocketGraphQlTester unauthenticatedWs = unauthenticatedWsTester();

            Flux<Object> flux =
                    unauthenticatedWs.document("""
                            subscription {
                              notificationEvents {
                                __typename
                              }
                            }
                            """).executeSubscription().toFlux("notificationEvents", Object.class);

            StepVerifier.create(flux).expectError().verify(VERIFY_TIMEOUT);
        }
    }
}

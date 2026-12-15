package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class WebSocketSubscriptionIntegrationTest extends AbstractIntegrationTest {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {};

    private static final Duration VERIFY_TIMEOUT = Duration.ofSeconds(10);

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

        @Test
        void rosterUpdated_blockedJoiner_isHiddenUser_bystanderSeesUser() throws InterruptedException {
            String viewerSub = "ws-roster-viewer";
            String bystanderSub = "ws-roster-bystander";
            HttpGraphQlTester ownerHttp = authenticatedTester("ws-roster-owner");
            HttpGraphQlTester joinerHttp = authenticatedTester("ws-roster-joiner");
            HttpGraphQlTester viewerHttp = authenticatedTester(viewerSub);
            provisionUser(authenticatedTester(bystanderSub));
            Long ownerId = getCurrentUserId(ownerHttp);
            Long joinerId = getCurrentUserId(joinerHttp);
            Long viewerId = getCurrentUserId(viewerHttp);
            String gameId = createPublicBasketballGameAndGetId(ownerHttp);
            String awayId = addTeam(ownerHttp, gameId, "Away", ownerId);
            String homeId = addTeam(ownerHttp, gameId, "Home", ownerId);
            String teamId = homeId.equals(gameId) ? awayId : homeId;
            joinerHttp
                    .document("mutation { blockUser(input: { userId: %d }) { __typename } }".formatted(viewerId))
                    .execute()
                    .path("blockUser.__typename")
                    .entity(String.class)
                    .isEqualTo("BlockUserResponse");

            String subscription = """
                    subscription {
                      gameEvents(gameId: %s) {
                        __typename
                        ... on TeamRosterUpdatedEvent {
                          teamInstance { roster { __typename ... on User { id } ... on HiddenUser { id } } }
                        }
                      }
                    }
                    """.formatted(gameId);
            AtomicReference<Object> eventHandle = new AtomicReference<>();
            StepVerifier viewerVerifier = StepVerifier.create(authenticatedWsTester(viewerSub)
                            .document(subscription)
                            .executeSubscription()
                            .toFlux())
                    .assertNext(response -> {
                        List<Map<String, Object>> roster = roster(response);
                        assertThat(roster)
                                .extracting(entry -> entry.get("__typename"))
                                .as("roster types")
                                .containsExactly("User", "HiddenUser");
                        assertThat(ownerId.toString().equals(roster.getFirst().get("id")))
                                .as("the visible entry is the owner")
                                .isTrue();
                        assertThat(joinerId.toString().equals(roster.getLast().get("id")))
                                .as("hidden entry carries the account id")
                                .isFalse();
                        eventHandle.set(roster.getLast().get("id"));
                    })
                    .thenCancel()
                    .verifyLater();
            StepVerifier bystanderVerifier = StepVerifier.create(authenticatedWsTester(bystanderSub)
                            .document(subscription)
                            .executeSubscription()
                            .toFlux())
                    .assertNext(response -> {
                        List<Map<String, Object>> roster = roster(response);
                        assertThat(roster)
                                .extracting(entry -> entry.get("__typename"))
                                .as("roster types")
                                .containsExactly("User", "User");
                        Set<Object> ids =
                                roster.stream().map(entry -> entry.get("id")).collect(Collectors.toSet());
                        assertThat(ids.equals(Set.of(ownerId.toString(), joinerId.toString())))
                                .as("the roster is the owner and the joiner")
                                .isTrue();
                    })
                    .thenCancel()
                    .verifyLater();

            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            joinerHttp
                    .document("""
                            mutation {
                              addUserToTeamInstance(input: { teamInstanceId: %s, userId: %d }) { __typename }
                            }
                            """.formatted(teamId, joinerId))
                    .execute()
                    .path("addUserToTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("AddUserToTeamInstanceResponse");

            viewerVerifier.verify(VERIFY_TIMEOUT);
            bystanderVerifier.verify(VERIFY_TIMEOUT);

            List<Map<String, Object>> queried = viewerHttp
                    .document("""
                            query {
                              game(id: %s) { participants(first: 10) { edges { node { ... on TeamInstance {
                                id roster { __typename ... on User { id } ... on HiddenUser { id } }
                              } } } } }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.participants.edges[*].node")
                    .entityList(MAP)
                    .get()
                    .stream()
                    .filter(team -> teamId.equals(team.get("id")))
                    .map(team -> entries(team.get("roster")))
                    .findFirst()
                    .orElseThrow();
            assertThat(queried)
                    .extracting(entry -> entry.get("__typename"))
                    .as("queried roster types")
                    .containsExactly("User", "HiddenUser");
            assertThat(queried.getLast().get("id").equals(eventHandle.get()))
                    .as("the event's handle equals the game read's handle")
                    .isTrue();
        }

        private String addTeam(HttpGraphQlTester owner, String gameId, String name, Long playerId) {
            return owner.document("""
                            mutation {
                              addGameParticipant(input: { teamInstance: { gameId: %s, name: "%s", userIds: [%d] } }) {
                                ... on AddGameParticipantResponse { participant { id } }
                              }
                            }
                            """.formatted(gameId, name, playerId))
                    .execute()
                    .path("addGameParticipant.participant.id")
                    .entity(String.class)
                    .get();
        }

        private List<Map<String, Object>> roster(GraphQlTester.Response response) {
            return response.path("gameEvents.teamInstance.roster")
                    .entityList(MAP)
                    .get();
        }

        @SuppressWarnings("unchecked")
        private static List<Map<String, Object>> entries(Object roster) {
            return (List<Map<String, Object>>) roster;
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

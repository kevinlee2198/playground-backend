package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import graphql.GraphQLContext;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.awaitility.Awaitility;
import org.dataloader.DataLoaderRegistry;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;
import tools.jackson.databind.ObjectMapper;

class WebSocketSubscriptionIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private BatchLoaderRegistry batchLoaderRegistry;

    @Autowired
    private NotificationEventPublisher notificationEventPublisher;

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
                    .toFlux("gameEvents", Object.class)
                    .skip(1);

            StepVerifier verifier =
                    StepVerifier.create(flux).expectNextCount(1).thenCancel().verifyLater();

            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            startGame(userHttp, gameId);

            verifier.verify(VERIFY_TIMEOUT);
        }

        @Test
        void gameEvents_answersCanForEachSubscriber() throws InterruptedException {
            String ownerSub = "ws-game-can-owner";
            String strangerSub = "ws-game-can-stranger";
            HttpGraphQlTester ownerHttp = authenticatedTester(ownerSub);
            HttpGraphQlTester strangerHttp = authenticatedTester(strangerSub);
            provisionUser(ownerHttp);
            provisionUser(strangerHttp);
            String gameId = createTennisSinglesGameAndGetId(ownerHttp);

            String subscription = """
                    subscription {
                      gameEvents(gameId: %s) {
                        __typename
                        ... on GameChangedEvent { game { can(action: DELETE) } }
                      }
                    }
                    """.formatted(gameId);
            StepVerifier ownerVerifier = StepVerifier.create(authenticatedWsTester(ownerSub)
                            .document(subscription)
                            .executeSubscription()
                            .toFlux()
                            .skip(1))
                    .assertNext(response -> response.path("gameEvents.game.can")
                            .entity(Boolean.class)
                            .isEqualTo(true))
                    .thenCancel()
                    .verifyLater();
            StepVerifier strangerVerifier = StepVerifier.create(authenticatedWsTester(strangerSub)
                            .document(subscription)
                            .executeSubscription()
                            .toFlux()
                            .skip(1))
                    .assertNext(response -> response.path("gameEvents.game.can")
                            .entity(Boolean.class)
                            .isEqualTo(false))
                    .thenCancel()
                    .verifyLater();

            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            startGame(ownerHttp, gameId);

            ownerVerifier.verify(VERIFY_TIMEOUT);
            strangerVerifier.verify(VERIFY_TIMEOUT);
        }

        @Test
        void someoneInABlockJoins_theirNameIsMissingForTheViewer_andShownToABystander() throws InterruptedException {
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
            String teamId = addTeam(ownerHttp, gameId, "Home", ownerId);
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
                        ... on GameChangedEvent { game { %s } }
                      }
                    }
                    """.formatted(gameId, RosterQueries.ATHLETES);
            StepVerifier viewerVerifier = StepVerifier.create(authenticatedWsTester(viewerSub)
                            .document(subscription)
                            .executeSubscription()
                            .toFlux()
                            .skip(1))
                    .assertNext(response ->
                            assertThat(accountsOnTheTeam(response)).containsExactly(ownerId.toString(), null))
                    .thenCancel()
                    .verifyLater();
            StepVerifier bystanderVerifier = StepVerifier.create(authenticatedWsTester(bystanderSub)
                            .document(subscription)
                            .executeSubscription()
                            .toFlux()
                            .skip(1))
                    .assertNext(response -> assertThat(accountsOnTheTeam(response))
                            .containsExactly(ownerId.toString(), joinerId.toString()))
                    .thenCancel()
                    .verifyLater();

            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            RosterMutations.sideFrom(joinerHttp, RosterMutations.addToTeam(gameId, teamId, joinerId));

            viewerVerifier.verify(VERIFY_TIMEOUT);
            bystanderVerifier.verify(VERIFY_TIMEOUT);
        }

        @Test
        void subscriptionDataLoaders_cacheByDefault() {
            DataLoaderRegistry registry = new DataLoaderRegistry();
            batchLoaderRegistry.registerDataLoaders(
                    registry, GraphQLContext.newContext().build());

            assertThat(registry.getDataLoaders())
                    .isNotEmpty()
                    .allSatisfy(loader ->
                            assertThat(loader.getOptions().cachingEnabled()).isTrue());
        }

        @Test
        void blockMidSubscription_nextRosterEventHidesThePerson_unblockShowsThemAgain() throws InterruptedException {
            String viewerSub = "ws-mid-roster-viewer";
            HttpGraphQlTester ownerHttp = authenticatedTester("ws-mid-roster-owner");
            HttpGraphQlTester memberHttp = authenticatedTester("ws-mid-roster-member");
            HttpGraphQlTester viewerHttp = authenticatedTester(viewerSub);
            Long ownerId = getCurrentUserId(ownerHttp);
            Long memberId = getCurrentUserId(memberHttp);
            Long viewerId = getCurrentUserId(viewerHttp);
            String gameId = createPublicBasketballGameAndGetId(ownerHttp);
            String teamId = addTeam(ownerHttp, gameId, "Home", ownerId);
            RosterMutations.sideFrom(memberHttp, RosterMutations.addToTeam(gameId, teamId, memberId));

            List<List<Object>> events = new CopyOnWriteArrayList<>();
            Disposable subscription = teamEvents(viewerSub, gameId).subscribe(events::add);
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            RosterMutations.sideFrom(ownerHttp, RosterMutations.addGuestToTeam(gameId, teamId, "First guest"));
            List<Object> beforeBlock = awaitEvent(events, 1);
            block(memberHttp, "blockUser", viewerId, "BlockUserResponse");
            RosterMutations.sideFrom(ownerHttp, RosterMutations.addGuestToTeam(gameId, teamId, "Second guest"));
            List<Object> afterBlock = awaitEvent(events, 2);
            block(memberHttp, "unblockUser", viewerId, "UnblockUserResponse");
            RosterMutations.sideFrom(ownerHttp, RosterMutations.addGuestToTeam(gameId, teamId, "Third guest"));
            List<Object> afterUnblock = awaitEvent(events, 3);
            subscription.dispose();

            assertThat(beforeBlock).containsExactly(ownerId.toString(), memberId.toString());
            assertThat(afterBlock).containsExactly(ownerId.toString(), null);
            assertThat(afterUnblock).containsExactly(ownerId.toString(), memberId.toString());
        }

        private Flux<List<Object>> teamEvents(String viewerSub, String gameId) {
            return authenticatedWsTester(viewerSub)
                    .document("""
                            subscription {
                              gameEvents(gameId: %s) {
                                __typename
                                ... on GameChangedEvent {
                                  game { %s }
                                }
                              }
                            }
                            """.formatted(gameId, RosterQueries.ATHLETES))
                    .executeSubscription()
                    .toFlux()
                    .filter(response -> "GameChangedEvent"
                            .equals(response.path("gameEvents.__typename")
                                    .entity(String.class)
                                    .get()))
                    .map(GameEvents::accountsOnTheTeam);
        }

        private void block(HttpGraphQlTester tester, String mutation, Long userId, String expectedTypename) {
            tester.document("mutation { %s(input: { userId: %d }) { __typename } }".formatted(mutation, userId))
                    .execute()
                    .path(mutation + ".__typename")
                    .entity(String.class)
                    .isEqualTo(expectedTypename);
        }

        private static <T> T awaitEvent(List<T> events, int number) {
            Awaitility.await().atMost(VERIFY_TIMEOUT).until(() -> events.size() >= number);
            return events.get(number - 1);
        }

        private static String addTeam(HttpGraphQlTester owner, String gameId, String name, Object... userIds) {
            return RosterMutations.sideFrom(owner, RosterMutations.addSide(gameId, name, userIds));
        }

        /** The account id of each athlete but the guests, or null for one without a name for the reader. */
        private static List<Object> accountsOnTheTeam(GraphQlTester.Response response) {
            return response.path("gameEvents.game.sides[0].athletes[*].person").entityList(MAP).get().stream()
                    .filter(person -> person.get("user") != null || person.get("name") == null)
                    .map(person -> AbstractGameRecordingIntegrationTest.map(person.get("user")))
                    .map(user -> user == null ? null : user.get("id"))
                    .toList();
        }
    }

    @Nested
    class NotificationEvents {

        @Test
        void eventForADeclinedPrivateGameInvitation_gameNull_streamGoesOn() throws InterruptedException {
            String inviteeSub = "ws-notif-missing-invitee";
            HttpGraphQlTester ownerHttp = authenticatedTester("ws-notif-missing-owner");
            HttpGraphQlTester inviteeHttp = authenticatedTester(inviteeSub);
            Long ownerId = getCurrentUserId(ownerHttp);
            Long inviteeId = getCurrentUserId(inviteeHttp);
            String gameId = ownerHttp
                    .document("""
                            mutation {
                              createGame(input: {
                                requestId: "%s", sport: { tennis: { format: SINGLES } },
                                localStart: "2026-04-01T18:00", timeZone: "UTC", visibility: PRIVATE
                              }) {
                                ... on CreateGameResponse { game { id } }
                              }
                            }
                            """.formatted(UUID.randomUUID()))
                    .execute()
                    .path("createGame.game.id")
                    .entity(String.class)
                    .get();

            List<GraphQlTester.Response> events = new CopyOnWriteArrayList<>();
            AtomicReference<String> ended = new AtomicReference<>();
            Disposable subscription = authenticatedWsTester(inviteeSub)
                    .document("""
                            subscription {
                              notificationEvents {
                                notification {
                                  id
                                  __typename
                                  ... on GameInvitationReceivedNotification { game { id } }
                                  ... on NewFollowerNotification { follower { id } }
                                }
                              }
                            }
                            """)
                    .executeSubscription()
                    .toFlux()
                    .skip(1)
                    .subscribe(events::add, error -> ended.set("error: " + error), () -> ended.set("complete"));
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            String invitationId = ownerHttp
                    .document("""
                            mutation {
                              sendGameInvitations(input: { gameId: %s, userIds: [%d] }) {
                                ... on SendGameInvitationsResponse { invitations { id } }
                              }
                            }
                            """.formatted(gameId, inviteeId))
                    .execute()
                    .path("sendGameInvitations.invitations[0].id")
                    .entity(String.class)
                    .get();
            Awaitility.await().atMost(VERIFY_TIMEOUT).until(() -> !events.isEmpty() || ended.get() != null);
            String notificationId = events.getFirst()
                    .path("notificationEvents.notification.id")
                    .entity(String.class)
                    .get();
            inviteeHttp
                    .document("""
                            mutation {
                              declineGameInvitation(input: { invitationId: %s }) {
                                ... on DeclineGameInvitationResponse { id }
                              }
                            }
                            """.formatted(invitationId))
                    .execute()
                    .path("declineGameInvitation.id")
                    .hasValue();
            notificationEventPublisher.publish(new NotificationEvent(inviteeId, Long.valueOf(notificationId)));
            followUser(ownerHttp, inviteeId);
            Awaitility.await().atMost(VERIFY_TIMEOUT).until(() -> events.size() >= 3 || ended.get() != null);
            subscription.dispose();

            assertThat(ended.get()).as("how the stream ended").isNull();
            events.getFirst()
                    .path("notificationEvents.notification.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId);
            events.get(1)
                    .path("notificationEvents.notification.__typename")
                    .entity(String.class)
                    .isEqualTo("GameInvitationReceivedNotification")
                    .path("notificationEvents.notification.game")
                    .valueIsNull();
            events.get(2)
                    .path("notificationEvents.notification.__typename")
                    .entity(String.class)
                    .isEqualTo("NewFollowerNotification")
                    .path("notificationEvents.notification.follower.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(ownerId));
        }

        @Test
        void eventForANotificationDeletedBeforeDelivery_notificationNull_streamGoesOn() throws InterruptedException {
            String followeeSub = "ws-notif-gone-followee";
            HttpGraphQlTester followerHttp = authenticatedTester("ws-notif-gone-follower");
            HttpGraphQlTester followeeHttp = authenticatedTester(followeeSub);
            Long followerId = getCurrentUserId(followerHttp);
            Long followeeId = getCurrentUserId(followeeHttp);
            followeeHttp
                    .document("""
                            mutation {
                              updateUserPreferences(input: { profileVisibility: PRIVATE }) {
                                ... on UpdateUserPreferencesResponse { preferences { profileVisibility } }
                              }
                            }
                            """)
                    .execute()
                    .path("updateUserPreferences.preferences.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PRIVATE");

            List<GraphQlTester.Response> events = new CopyOnWriteArrayList<>();
            AtomicReference<String> ended = new AtomicReference<>();
            Disposable subscription = authenticatedWsTester(followeeSub)
                    .document("""
                            subscription {
                              notificationEvents {
                                notification { id ... on FollowRequestReceivedNotification { requester { id } } }
                              }
                            }
                            """)
                    .executeSubscription()
                    .toFlux()
                    .skip(1)
                    .subscribe(events::add, error -> ended.set("error: " + error), () -> ended.set("complete"));
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            String requestId = requestToFollow(followerHttp, followeeId);
            Awaitility.await().atMost(VERIFY_TIMEOUT).until(() -> !events.isEmpty() || ended.get() != null);
            String notificationId = events.getFirst()
                    .path("notificationEvents.notification.id")
                    .entity(String.class)
                    .get();
            followerHttp
                    .document("mutation { cancelFollowRequest(input: { requestId: %s }) { __typename } }"
                            .formatted(requestId))
                    .execute()
                    .path("cancelFollowRequest.__typename")
                    .entity(String.class)
                    .isEqualTo("CancelFollowRequestResponse");
            Awaitility.await().atMost(VERIFY_TIMEOUT).until(() -> events.size() >= 2 || ended.get() != null);
            notificationEventPublisher.publish(new NotificationEvent(followeeId, Long.valueOf(notificationId)));
            requestToFollow(followerHttp, followeeId);
            Awaitility.await().atMost(VERIFY_TIMEOUT).until(() -> events.size() >= 4 || ended.get() != null);
            subscription.dispose();

            assertThat(ended.get()).as("how the stream ended").isNull();
            events.getFirst()
                    .path("notificationEvents.notification.requester.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(followerId));
            events.get(1).path("notificationEvents.notification").valueIsNull();
            events.get(2).path("notificationEvents.notification").valueIsNull();
            events.get(3)
                    .path("notificationEvents.notification.requester.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(followerId));
        }

        private String requestToFollow(HttpGraphQlTester follower, Long privateUserId) {
            return follower.document("""
                            mutation {
                              followUser(input: { userId: %d }) {
                                ... on FollowRequestSentResponse { followRequest { id } }
                              }
                            }
                            """.formatted(privateUserId))
                    .execute()
                    .path("followUser.followRequest.id")
                    .entity(String.class)
                    .get();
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
                    .toFlux("gameEvents", Object.class)
                    .skip(1);

            StepVerifier.create(flux).expectError().verify(VERIFY_TIMEOUT);
        }
    }

    @Nested
    class AddressOfThePage {

        @LocalServerPort
        private int serverPort;

        @Autowired
        private ObjectMapper json;

        @Test
        void pageOnTheAllowedAddress_getsALiveConnection() {
            connectWith(Map.of("Origin", WEB_ORIGIN));
        }

        @Test
        void pageOnAnotherAddress_isRefused() {
            assertThatThrownBy(() -> connectWith(Map.of("Origin", "https://elsewhere.test")))
                    .cause()
                    .isInstanceOfSatisfying(
                            WebSocketHandshakeException.class,
                            refusal -> assertThat(refusal.getResponse().statusCode())
                                    .isEqualTo(403));
        }

        @Test
        void clientThatIsNotAPage_getsALiveConnection() {
            connectWith(Map.of());
        }

        private void connectWith(Map<String, String> headers) {
            URI address = URI.create("ws://localhost:" + serverPort + "/graphql");
            try (HttpClient client = HttpClient.newHttpClient();
                    GraphQlSocket _ = GraphQlSocket.connect(client, address, json, Map.of(), headers)) {}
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

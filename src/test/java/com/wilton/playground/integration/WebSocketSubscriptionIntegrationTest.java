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
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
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
                        ... on GameChangedEvent { game { participants(first: 10) { edges { node { ... on TeamInstance {
                          roster { __typename ... on User { id } ... on HiddenUser { id } }
                        } } } } } }
                      }
                    }
                    """.formatted(gameId);
            AtomicReference<Object> eventHandle = new AtomicReference<>();
            StepVerifier viewerVerifier = StepVerifier.create(authenticatedWsTester(viewerSub)
                            .document(subscription)
                            .executeSubscription()
                            .toFlux()
                            .skip(1))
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
                            .toFlux()
                            .skip(1))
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
            memberHttp
                    .document("""
                            mutation {
                              addUserToTeamInstance(input: { teamInstanceId: %s, userId: %d }) { __typename }
                            }
                            """.formatted(teamId, memberId))
                    .execute()
                    .path("addUserToTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("AddUserToTeamInstanceResponse");

            List<List<Map<String, Object>>> events = new CopyOnWriteArrayList<>();
            Disposable subscription =
                    rosterEvents(viewerSub, gameId, """
                            roster { __typename ... on User { id } ... on HiddenUser { id } }
                            """, "roster").subscribe(events::add);
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            addGuest(ownerHttp, teamId, "First guest");
            List<Map<String, Object>> beforeBlock = awaitEvent(events, 1);
            block(memberHttp, "blockUser", viewerId, "BlockUserResponse");
            addGuest(ownerHttp, teamId, "Second guest");
            List<Map<String, Object>> afterBlock = awaitEvent(events, 2);
            block(memberHttp, "unblockUser", viewerId, "UnblockUserResponse");
            addGuest(ownerHttp, teamId, "Third guest");
            List<Map<String, Object>> afterUnblock = awaitEvent(events, 3);
            subscription.dispose();

            Set<String> ownerAndMember = Set.of(ownerId.toString(), memberId.toString());
            assertThat(beforeBlock)
                    .extracting(entry -> entry.get("__typename"))
                    .as("roster types before the block")
                    .containsExactly("User", "User");
            assertThat(ids(beforeBlock).equals(ownerAndMember))
                    .as("before the block the roster is the owner and the member")
                    .isTrue();
            assertThat(afterBlock)
                    .extracting(entry -> entry.get("__typename"))
                    .as("roster types after the block")
                    .containsExactly("User", "HiddenUser");
            assertThat(ownerId.toString().equals(afterBlock.getFirst().get("id")))
                    .as("after the block the visible entry is the owner")
                    .isTrue();
            assertThat(afterUnblock)
                    .extracting(entry -> entry.get("__typename"))
                    .as("roster types after the unblock")
                    .containsExactly("User", "User");
            assertThat(ids(afterUnblock).equals(ownerAndMember))
                    .as("after the unblock the roster is the owner and the member")
                    .isTrue();
        }

        @Test
        void blockMidSubscription_guestAddedByNullOnTheNextEvent() throws InterruptedException {
            String viewerSub = "ws-mid-guest-viewer";
            HttpGraphQlTester ownerHttp = authenticatedTester("ws-mid-guest-owner");
            HttpGraphQlTester viewerHttp = authenticatedTester(viewerSub);
            Long ownerId = getCurrentUserId(ownerHttp);
            Long viewerId = getCurrentUserId(viewerHttp);
            String gameId = createPublicBasketballGameAndGetId(ownerHttp);
            String teamId = addTeam(ownerHttp, gameId, "Home", ownerId);
            String guestId = addGuest(ownerHttp, teamId, "Existing guest");

            List<List<Map<String, Object>>> events = new CopyOnWriteArrayList<>();
            Disposable subscription =
                    rosterEvents(viewerSub, gameId, """
                            guests { id displayName addedBy { id } }
                            """, "guests").subscribe(events::add);
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            addGuest(ownerHttp, teamId, "Second guest");
            Map<String, Object> beforeBlock = guest(awaitEvent(events, 1), guestId);
            block(ownerHttp, "blockUser", viewerId, "BlockUserResponse");
            addGuest(ownerHttp, teamId, "Third guest");
            Map<String, Object> afterBlock = guest(awaitEvent(events, 2), guestId);
            subscription.dispose();

            assertThat(afterBlock.get("displayName")).isEqualTo(beforeBlock.get("displayName"));
            assertThat(Map.of("id", ownerId.toString()).equals(beforeBlock.get("addedBy")))
                    .as("before the block the guest's adder is the owner")
                    .isTrue();
            assertThat(afterBlock.get("addedBy") == null)
                    .as("after the block the guest's adder is withheld")
                    .isTrue();
        }

        private Flux<List<Map<String, Object>>> rosterEvents(
                String viewerSub, String gameId, String teamInstanceSelection, String field) {
            return authenticatedWsTester(viewerSub)
                    .document("""
                            subscription {
                              gameEvents(gameId: %s) {
                                __typename
                                ... on GameChangedEvent {
                                  game { participants(first: 10) { edges { node { ... on TeamInstance { %s } } } } }
                                }
                              }
                            }
                            """.formatted(gameId, teamInstanceSelection))
                    .executeSubscription()
                    .toFlux()
                    .filter(response -> "GameChangedEvent"
                            .equals(response.path("gameEvents.__typename")
                                    .entity(String.class)
                                    .get()))
                    .map(response -> response.path("gameEvents.game.participants.edges[0].node." + field)
                            .entityList(MAP)
                            .get());
        }

        private String addGuest(HttpGraphQlTester owner, String teamId, String displayName) {
            List<Map<String, Object>> guests = owner.document("""
                            mutation {
                              addGuestToTeamInstance(input: { teamInstanceId: %s, displayName: "%s" }) {
                                ... on AddGuestToTeamInstanceResponse { teamInstance { guests { id displayName } } }
                              }
                            }
                            """.formatted(teamId, displayName))
                    .execute()
                    .path("addGuestToTeamInstance.teamInstance.guests")
                    .entityList(MAP)
                    .get();
            return guests.stream()
                    .filter(guest -> displayName.equals(guest.get("displayName")))
                    .map(guest -> (String) guest.get("id"))
                    .findFirst()
                    .orElseThrow();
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

        private static Set<Object> ids(List<Map<String, Object>> entries) {
            return entries.stream().map(entry -> entry.get("id")).collect(Collectors.toSet());
        }

        private static Map<String, Object> guest(List<Map<String, Object>> guests, String guestId) {
            return guests.stream()
                    .filter(guest -> guestId.equals(guest.get("id")))
                    .findFirst()
                    .orElseThrow();
        }

        private String addTeam(HttpGraphQlTester owner, String gameId, String name, Long... playerIds) {
            return owner.document("""
                            mutation {
                              addGameParticipant(input: { teamInstance: {
                                requestId: "%s", gameId: %s, name: "%s", userIds: %s
                              } }) {
                                ... on AddGameParticipantResponse { participant { id } }
                              }
                            }
                            """.formatted(UUID.randomUUID(), gameId, name, Arrays.toString(playerIds)))
                    .execute()
                    .path("addGameParticipant.participant.id")
                    .entity(String.class)
                    .get();
        }

        private List<Map<String, Object>> roster(GraphQlTester.Response response) {
            return response.path("gameEvents.game.participants.edges[0].node.roster")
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

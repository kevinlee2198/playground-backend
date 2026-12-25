package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class NotificationIntegrationTest extends AbstractIntegrationTest {

    @Nested
    class NewFollowerNotification {

        private static final String USER1_ID = "notif-fr-user1";
        private static final String USER2_ID = "notif-fr-user2";

        @Test
        void followUser_createsNewFollowerNotificationForFollowee() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);
            Long user1InternalId = getCurrentUserId(user1);
            Long user2InternalId = getCurrentUserId(user2);

            followUser(user1, user2InternalId);

            awaitNotificationCount(user2, 1);

            user2.document("""
                            query {
                              notifications(first: 10) {
                                edges {
                                  node {
                                    __typename
                                    isRead
                                    ... on NewFollowerNotification {
                                      follower { id }
                                    }
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("notifications.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("notifications.edges[0].node.__typename")
                    .entity(String.class)
                    .isEqualTo("NewFollowerNotification")
                    .path("notifications.edges[0].node.isRead")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("notifications.edges[0].node.follower.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(user1InternalId));
        }
    }

    @Nested
    class ReadNotifications {

        private static final String USER1_ID = "notif-read-user1";
        private static final String USER2_ID = "notif-read-user2";

        @Test
        void readNotifications_marksAsRead() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);
            Long user2InternalId = getCurrentUserId(user2);

            followUser(user1, user2InternalId);

            awaitNotificationCount(user2, 1);

            String notificationId = user2.document("""
                            query {
                              notifications(first: 1) {
                                edges {
                                  node {
                                    id
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("notifications.edges[0].node.id")
                    .entity(String.class)
                    .get();

            user2.document("""
                            mutation {
                              readNotifications(input: { ids: [%s] }) {
                                ... on ReadNotificationsResponse {
                                  notifications {
                                    id
                                    isRead
                                  }
                                }
                              }
                            }
                            """.formatted(notificationId))
                    .execute()
                    .path("readNotifications.notifications[0].isRead")
                    .entity(Boolean.class)
                    .isEqualTo(true);

            user2.document("""
                            query {
                              notifications(first: 1) {
                                edges {
                                  node {
                                    isRead
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("notifications.edges[0].node.isRead")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }
    }

    @Nested
    class MissingGame {

        private static final ParameterizedTypeReference<Map<String, Object>> NODE =
                new ParameterizedTypeReference<>() {};

        private HttpGraphQlTester owner;
        private HttpGraphQlTester player;
        private Long playerId;

        @BeforeEach
        void setUp() {
            owner = authenticatedTester("notif-missing-owner");
            player = authenticatedTester("notif-missing-player");
            playerId = getCurrentUserId(player);
        }

        @Test
        void invitationDeclined_listLoads_gameAndInvitationNull_otherNotificationWhole() {
            Long ownerId = getCurrentUserId(owner);
            String gameId = createPrivateGame();
            String invitationId = invite(gameId);
            followUser(owner, playerId);
            awaitNotificationCount(player, 2);

            player.document("""
                            mutation {
                              declineGameInvitation(input: { invitationId: %s }) {
                                ... on DeclineGameInvitationResponse { id }
                              }
                            }
                            """.formatted(invitationId))
                    .execute()
                    .path("declineGameInvitation.id")
                    .entity(String.class)
                    .isEqualTo(invitationId);

            List<Map<String, Object>> nodes = notifications();

            assertThat(nodes).hasSize(2);
            assertThat(node(nodes, "GameInvitationReceivedNotification"))
                    .containsEntry("game", null)
                    .containsEntry("invitation", null);
            assertThat(node(nodes, "NewFollowerNotification"))
                    .containsEntry("follower", Map.of("id", String.valueOf(ownerId)));
        }

        @Test
        void startedPrivateGame_gameShownUntilPlayerRemoved_listStillLoads() {
            String gameId = createPrivateGame();
            String participantId = addPlayer(gameId);
            startGame(gameId);
            awaitNotificationCount(player, 1);
            assertThat(node(notifications(), "GameStartedNotification")).containsEntry("game", Map.of("id", gameId));

            owner.document("""
                            mutation {
                              removeGameParticipant(input: { individual: { id: %s } }) {
                                ... on RemoveGameParticipantResponse { id }
                              }
                            }
                            """.formatted(participantId))
                    .execute()
                    .path("removeGameParticipant.id")
                    .hasValue();

            assertThat(node(notifications(), "GameStartedNotification")).containsEntry("game", null);
        }

        @Test
        void gameDeleted_listLoads_everyGameNull() {
            String gameId = createPrivateGame();
            invite(gameId);
            addPlayer(gameId);
            startGame(gameId);
            awaitNotificationCount(player, 2);

            owner.document("""
                            mutation {
                              deleteGame(input: { id: %s }) {
                                ... on DeleteGameResponse { id }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("deleteGame.id")
                    .entity(String.class)
                    .isEqualTo(gameId);

            List<Map<String, Object>> nodes = notifications();

            assertThat(node(nodes, "GameStartedNotification")).containsEntry("game", null);
            assertThat(node(nodes, "GameInvitationReceivedNotification"))
                    .containsEntry("game", null)
                    .containsEntry("invitation", null);
        }

        private String createPrivateGame() {
            return owner.document("""
                            mutation {
                              createGame(input: { tennis: {
                                requestId: "%s",
                                startDate: "2026-04-01T18:00:00Z", metadata: { format: SINGLES }, visibility: PRIVATE
                              } }) {
                                ... on CreateGameResponse { game { id } }
                              }
                            }
                            """.formatted(UUID.randomUUID()))
                    .execute()
                    .path("createGame.game.id")
                    .entity(String.class)
                    .get();
        }

        private String invite(String gameId) {
            return owner.document("""
                            mutation {
                              sendGameInvitations(input: { gameId: %s, userIds: [%d] }) {
                                ... on SendGameInvitationsResponse { invitations { id } }
                              }
                            }
                            """.formatted(gameId, playerId))
                    .execute()
                    .path("sendGameInvitations.invitations[0].id")
                    .entity(String.class)
                    .get();
        }

        private String addPlayer(String gameId) {
            return owner.document("""
                            mutation {
                              addGameParticipant(input: { individual: { gameId: %s, userId: %d } }) {
                                ... on AddGameParticipantResponse { participant { id } }
                              }
                            }
                            """.formatted(gameId, playerId))
                    .execute()
                    .path("addGameParticipant.participant.id")
                    .entity(String.class)
                    .get();
        }

        private void startGame(String gameId) {
            owner.document("""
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

        private List<Map<String, Object>> notifications() {
            return player.document("""
                            query {
                              notifications(first: 10) {
                                edges {
                                  node {
                                    __typename
                                    ... on GameStartedNotification { game { id } }
                                    ... on GameInvitationReceivedNotification { game { id } invitation { id } }
                                    ... on NewFollowerNotification { follower { id } }
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("notifications.edges[*].node")
                    .entityList(NODE)
                    .get();
        }

        private static Map<String, Object> node(List<Map<String, Object>> nodes, String typename) {
            return nodes.stream()
                    .filter(node -> typename.equals(node.get("__typename")))
                    .findFirst()
                    .orElseThrow();
        }
    }
}

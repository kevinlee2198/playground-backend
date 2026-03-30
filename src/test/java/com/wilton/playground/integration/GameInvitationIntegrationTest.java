package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GameInvitationIntegrationTest extends AbstractIntegrationTest {

    // -------------------------------------------------------------------------
    // Helper methods
    // -------------------------------------------------------------------------

    private String createPrivateGame(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { tennis: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: SINGLES },
                            visibility: PRIVATE
                          }}) {
                            ... on CreateGameResponse {
                              game { id }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String sendInvitation(HttpGraphQlTester tester, String gameId, String userId) {
        return tester.document("""
                        mutation {
                          sendGameInvitation(input: { gameId: %s, userId: "%s" }) {
                            ... on SendGameInvitationResponse {
                              invitation { id }
                            }
                          }
                        }
                        """.formatted(gameId, userId))
                .execute()
                .path("sendGameInvitation.invitation.id")
                .entity(String.class)
                .get();
    }

    private void acceptInvitation(HttpGraphQlTester tester, String invitationId) {
        tester.document("""
                        mutation {
                          acceptGameInvitation(input: { invitationId: %s }) {
                            ... on AcceptGameInvitationResponse {
                              invitation { id status }
                            }
                          }
                        }
                        """.formatted(invitationId))
                .execute()
                .path("acceptGameInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    private void declineInvitation(HttpGraphQlTester tester, String invitationId) {
        tester.document("""
                        mutation {
                          declineGameInvitation(input: { invitationId: %s }) {
                            ... on DeclineGameInvitationResponse {
                              id
                            }
                          }
                        }
                        """.formatted(invitationId))
                .execute()
                .path("declineGameInvitation.id")
                .entity(String.class)
                .isEqualTo(invitationId);
    }

    private void cancelInvitation(HttpGraphQlTester tester, String invitationId) {
        tester.document("""
                        mutation {
                          cancelGameInvitation(input: { invitationId: %s }) {
                            ... on CancelGameInvitationResponse {
                              invitation { id status }
                            }
                          }
                        }
                        """.formatted(invitationId))
                .execute()
                .path("cancelGameInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("CANCELLED");
    }

    private void finalizeGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          finalizeGameResults(input: { id: %s }) {
                            ... on FinalizeGameResultsResponse { game { id } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("finalizeGameResults.game.id")
                .hasValue();
    }

    private void completeGame(HttpGraphQlTester tester, String gameId) {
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

        tester.document("""
                        mutation {
                          endGame(input: { id: %s }) {
                            ... on EndGameResponse { game { id } }
                          }
                        }
                        """.formatted(gameId)).execute().path("endGame.game.id").hasValue();
    }

    // -------------------------------------------------------------------------
    // SendInvitation
    // -------------------------------------------------------------------------

    @Nested
    class SendInvitation {

        private static final String OWNER_ID = "inv-send-owner";
        private static final String INVITEE_ID = "inv-send-invitee";

        @Test
        void ownerSendsInvitation_returnsPendingInvitation() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID);
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);

            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: "%s" }) {
                                __typename
                                ... on SendGameInvitationResponse {
                                  invitation {
                                    id
                                    status
                                    invitee { id }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, INVITEE_ID))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("SendGameInvitationResponse")
                    .path("sendGameInvitation.invitation.status")
                    .entity(String.class)
                    .isEqualTo("PENDING")
                    .path("sendGameInvitation.invitation.invitee.id")
                    .entity(String.class)
                    .isEqualTo(INVITEE_ID);
        }

        @Test
        void sendInvitationToNonExistentUser_returnsUserNotFoundError() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-nf");

            String gameId = createTennisSinglesGameAndGetId(ownerTester);

            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: "user-does-not-exist" }) {
                                __typename
                                ... on UserNotFoundError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("UserNotFoundError");
        }

        @Test
        void sendInvitationToCompleteGame_returnsGameCompleteError() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-cmp");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID + "-cmp");
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            completeGame(ownerTester, gameId);

            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: "%s" }) {
                                __typename
                                ... on GameCompleteError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId, INVITEE_ID + "-cmp"))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("GameCompleteError");
        }

        @Test
        void sendInvitationToFinalizedGame_returnsGameCompleteError() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-fin");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID + "-fin");
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            completeGame(ownerTester, gameId);
            finalizeGame(ownerTester, gameId);

            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: "%s" }) {
                                __typename
                                ... on GameCompleteError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId, INVITEE_ID + "-fin"))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("GameCompleteError");
        }

        @Test
        void sendDuplicateInvitation_returnsAlreadyInvitedError() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-dup");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID + "-dup");
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            sendInvitation(ownerTester, gameId, INVITEE_ID + "-dup");

            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: "%s" }) {
                                __typename
                                ... on AlreadyInvitedError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId, INVITEE_ID + "-dup"))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("AlreadyInvitedError");
        }
    }

    // -------------------------------------------------------------------------
    // AcceptInvitation
    // -------------------------------------------------------------------------

    @Nested
    class AcceptInvitation {

        private static final String OWNER_ID = "inv-accept-owner";
        private static final String INVITEE_ID = "inv-accept-invitee";

        @Test
        void inviteeAcceptsInvitation_statusChangesToAccepted() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID);
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, INVITEE_ID);

            inviteeTester
                    .document("""
                            mutation {
                              acceptGameInvitation(input: { invitationId: %s }) {
                                __typename
                                ... on AcceptGameInvitationResponse {
                                  invitation {
                                    id
                                    status
                                  }
                                }
                              }
                            }
                            """.formatted(invitationId))
                    .execute()
                    .path("acceptGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("AcceptGameInvitationResponse")
                    .path("acceptGameInvitation.invitation.status")
                    .entity(String.class)
                    .isEqualTo("ACCEPTED");
        }

        @Test
        void acceptNonPendingInvitation_returnsInvalidInvitationStatusError() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-np");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID + "-np");
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, INVITEE_ID + "-np");

            // Cancel the invitation so it is no longer PENDING
            cancelInvitation(ownerTester, invitationId);

            inviteeTester
                    .document("""
                            mutation {
                              acceptGameInvitation(input: { invitationId: %s }) {
                                __typename
                                ... on InvalidInvitationStatusError {
                                  message
                                }
                              }
                            }
                            """.formatted(invitationId))
                    .execute()
                    .path("acceptGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidInvitationStatusError");
        }
    }

    // -------------------------------------------------------------------------
    // DeclineInvitation
    // -------------------------------------------------------------------------

    @Nested
    class DeclineInvitation {

        private static final String OWNER_ID = "inv-decline-owner";
        private static final String INVITEE_ID = "inv-decline-invitee";

        @Test
        void inviteeDeclines_invitationIsDeleted() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID);
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, INVITEE_ID);

            declineInvitation(inviteeTester, invitationId);

            // After decline, the invitation is deleted; trying to accept it returns InvitationNotFoundError
            inviteeTester
                    .document("""
                            mutation {
                              acceptGameInvitation(input: { invitationId: %s }) {
                                __typename
                                ... on InvitationNotFoundError {
                                  message
                                }
                              }
                            }
                            """.formatted(invitationId))
                    .execute()
                    .path("acceptGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationNotFoundError");
        }

        @Test
        void canReInviteAfterDecline_newInvitationCreated() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-ri");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID + "-ri");
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String firstInvitationId = sendInvitation(ownerTester, gameId, INVITEE_ID + "-ri");

            declineInvitation(inviteeTester, firstInvitationId);

            // Re-invite — service reuses the deleted record or creates a new one; either way it must succeed
            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: "%s" }) {
                                __typename
                                ... on SendGameInvitationResponse {
                                  invitation {
                                    id
                                    status
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, INVITEE_ID + "-ri"))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("SendGameInvitationResponse")
                    .path("sendGameInvitation.invitation.status")
                    .entity(String.class)
                    .isEqualTo("PENDING");
        }
    }

    // -------------------------------------------------------------------------
    // CancelInvitation
    // -------------------------------------------------------------------------

    @Nested
    class CancelInvitation {

        private static final String OWNER_ID = "inv-cancel-owner";
        private static final String INVITEE_ID = "inv-cancel-invitee";

        @Test
        void ownerCancels_statusChangesToCancelled() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID);
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, INVITEE_ID);

            ownerTester
                    .document("""
                            mutation {
                              cancelGameInvitation(input: { invitationId: %s }) {
                                __typename
                                ... on CancelGameInvitationResponse {
                                  invitation {
                                    id
                                    status
                                  }
                                }
                              }
                            }
                            """.formatted(invitationId))
                    .execute()
                    .path("cancelGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("CancelGameInvitationResponse")
                    .path("cancelGameInvitation.invitation.status")
                    .entity(String.class)
                    .isEqualTo("CANCELLED");
        }

        @Test
        void canReInviteAfterCancel_existingRecordReusedWithPendingStatus() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-ri");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID + "-ri");
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String firstInvitationId = sendInvitation(ownerTester, gameId, INVITEE_ID + "-ri");
            cancelInvitation(ownerTester, firstInvitationId);

            // Re-invite — must succeed and return PENDING
            String secondInvitationId = ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: "%s" }) {
                                ... on SendGameInvitationResponse {
                                  invitation { id status }
                                }
                              }
                            }
                            """.formatted(gameId, INVITEE_ID + "-ri"))
                    .execute()
                    .path("sendGameInvitation.invitation.id")
                    .entity(String.class)
                    .get();

            ownerTester
                    .document("""
                            query {
                              game(id: %s) {
                                invitations(first: 10) {
                                  edges {
                                    node { id status }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.invitations.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("game.invitations.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo(secondInvitationId);
        }
    }

    // -------------------------------------------------------------------------
    // PrivateGameVisibility
    // -------------------------------------------------------------------------

    @Nested
    class PrivateGameVisibility {

        private static final String OWNER_ID = "inv-priv-owner";
        private static final String UNINVITED_ID = "inv-priv-uninvited";
        private static final String INVITEE_ID = "inv-priv-invitee";

        @Test
        void uninvitedUserCannotSeePrivateGame() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester uninvitedTester = authenticatedTester(UNINVITED_ID);
            provisionUser(uninvitedTester);

            String gameId = createPrivateGame(ownerTester);

            uninvitedTester
                    .document("""
                            query {
                              game(id: %s) {
                                id
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .errors()
                    .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                    .verify()
                    .path("game")
                    .valueIsNull();
        }

        @Test
        void invitedUserWithPendingInvitationCanSeePrivateGame() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-p");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID + "-p");
            provisionUser(inviteeTester);

            String gameId = createPrivateGame(ownerTester);
            sendInvitation(ownerTester, gameId, INVITEE_ID + "-p");

            inviteeTester
                    .document("""
                            query {
                              game(id: %s) {
                                id
                                visibility
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("game.visibility")
                    .entity(String.class)
                    .isEqualTo("PRIVATE");
        }

        @Test
        void invitedUserWithAcceptedInvitationCanSelfJoinPrivateGame() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-a");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID + "-a");
            provisionUser(inviteeTester);

            String gameId = createPrivateGame(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, INVITEE_ID + "-a");
            acceptInvitation(inviteeTester, invitationId);

            // Get the invitee's player ID
            String playerId = getPlayerIdForUser(inviteeTester);

            // Invitee can self-join the private game as an individual participant
            inviteeTester
                    .document("""
                            mutation {
                              addGameParticipant(input: { individual: {
                                gameId: %s,
                                playerId: %s
                              }}) {
                                __typename
                                ... on AddGameParticipantResponse {
                                  participant {
                                    id
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, playerId))
                    .execute()
                    .path("addGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameParticipantResponse");
        }
    }

    // -------------------------------------------------------------------------
    // SearchFilters
    // -------------------------------------------------------------------------

    @Nested
    class SearchFilters {

        private static final String OWNER_ID = "inv-filter-owner";
        private static final String INVITEE_ID = "inv-filter-invitee";

        @Test
        void invitedToMe_returnsOnlyGamesWithPendingInvitations() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID);
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            sendInvitation(ownerTester, gameId, INVITEE_ID);

            inviteeTester
                    .document("""
                            query {
                              games(input: { invitedToMe: true }, first: 10) {
                                edges {
                                  node { id }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("games.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("games.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo(gameId);
        }

        @Test
        void myGames_returnsGamesWhereViewerIsParticipantManagerOrInvitee() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-mg");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID + "-mg");
            provisionUser(inviteeTester);

            // Create a game and invite the invitee
            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            sendInvitation(ownerTester, gameId, INVITEE_ID + "-mg");

            // Invitee sees the game via myGames filter (pending invitation)
            inviteeTester
                    .document("""
                            query {
                              games(input: { myGames: true }, first: 10) {
                                edges {
                                  node { id }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("games.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("games.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo(gameId);

            // Owner also sees their own game via myGames
            ownerTester
                    .document("""
                            query {
                              games(input: { myGames: true }, first: 10) {
                                edges {
                                  node { id }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("games.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("games.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo(gameId);
        }
    }

    // -------------------------------------------------------------------------
    // InvitationNotification
    // -------------------------------------------------------------------------

    @Nested
    class InvitationNotification {

        private static final String OWNER_ID = "inv-notif-owner";
        private static final String INVITEE_ID = "inv-notif-invitee";

        @Test
        void sendingInvitation_createsGameInvitationReceivedNotificationForInvitee() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID);
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            sendInvitation(ownerTester, gameId, INVITEE_ID);

            awaitNotificationCount(inviteeTester, 1);

            inviteeTester
                    .document("""
                            query {
                              notifications(first: 10) {
                                edges {
                                  node {
                                    __typename
                                    isRead
                                    ... on GameInvitationReceivedNotification {
                                      inviter { id }
                                      game { id }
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
                    .isEqualTo("GameInvitationReceivedNotification")
                    .path("notifications.edges[0].node.isRead")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("notifications.edges[0].node.inviter.id")
                    .entity(String.class)
                    .isEqualTo(OWNER_ID)
                    .path("notifications.edges[0].node.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId);
        }
    }

    // -------------------------------------------------------------------------
    // ViewerInvitation
    // -------------------------------------------------------------------------

    @Nested
    class ViewerInvitation {

        private static final String OWNER_ID = "inv-viewer-inv-owner";
        private static final String INVITEE_ID = "inv-viewer-inv-invitee";

        @Test
        void viewerInvitation_returnsViewersInvitationWhenQueryingGame() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID);
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, INVITEE_ID);

            inviteeTester
                    .document("""
                            query {
                              game(id: %s) {
                                viewerInvitation {
                                  id
                                  status
                                  invitee { id }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.viewerInvitation.id")
                    .entity(String.class)
                    .isEqualTo(invitationId)
                    .path("game.viewerInvitation.status")
                    .entity(String.class)
                    .isEqualTo("PENDING")
                    .path("game.viewerInvitation.invitee.id")
                    .entity(String.class)
                    .isEqualTo(INVITEE_ID);
        }

        @Test
        void viewerInvitation_returnsNullWhenNoInvitation() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID + "-n");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_ID + "-n");
            provisionUser(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);

            inviteeTester
                    .document("""
                            query {
                              game(id: %s) {
                                viewerInvitation {
                                  id
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.viewerInvitation")
                    .valueIsNull();
        }
    }

    // -------------------------------------------------------------------------
    // BlockedUser
    // -------------------------------------------------------------------------

    @Nested
    class BlockedUser {

        private static final String OWNER_ID = "inv-blocked-owner";
        private static final String BLOCKED_ID = "inv-blocked-user";

        @Test
        void cannotInviteBlockedUser_returnsUserBlockedError() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_ID);
            HttpGraphQlTester blockedTester = authenticatedTester(BLOCKED_ID);
            provisionUser(blockedTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);

            // Owner blocks the user
            ownerTester
                    .document("""
                            mutation {
                              blockUser(input: { userId: "%s" }) {
                                ... on BlockUserResponse {
                                  userId
                                }
                              }
                            }
                            """.formatted(BLOCKED_ID))
                    .execute()
                    .path("blockUser.userId")
                    .entity(String.class)
                    .isEqualTo(BLOCKED_ID);

            // Attempt to invite the blocked user
            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: "%s" }) {
                                __typename
                                ... on UserBlockedError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId, BLOCKED_ID))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("UserBlockedError");
        }
    }
}

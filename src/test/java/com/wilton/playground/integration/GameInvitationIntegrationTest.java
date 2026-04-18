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

    private String sendInvitation(HttpGraphQlTester tester, String gameId, Long userId) {
        return tester.document("""
                        mutation {
                          sendGameInvitation(input: { gameId: %s, userId: %d }) {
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

        private static final String OWNER_SUB = "inv-send-owner";
        private static final String INVITEE_SUB = "inv-send-invitee";

        @Test
        void ownerSendsInvitation_returnsPendingInvitation() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB);
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);

            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: %d }) {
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
                            """.formatted(gameId, inviteeId))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("SendGameInvitationResponse")
                    .path("sendGameInvitation.invitation.status")
                    .entity(String.class)
                    .isEqualTo("PENDING")
                    .path("sendGameInvitation.invitation.invitee.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(inviteeId));
        }

        @Test
        void sendInvitationToNonExistentUser_returnsUserNotFoundError() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-nf");

            String gameId = createTennisSinglesGameAndGetId(ownerTester);

            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: 999999 }) {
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
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-cmp");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-cmp");
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            completeGame(ownerTester, gameId);

            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: %d }) {
                                __typename
                                ... on GameCompleteError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId, inviteeId))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("GameCompleteError");
        }

        @Test
        void sendInvitationToFinalizedGame_returnsGameCompleteError() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-fin");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-fin");
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            completeGame(ownerTester, gameId);
            finalizeGame(ownerTester, gameId);

            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: %d }) {
                                __typename
                                ... on GameCompleteError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId, inviteeId))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("GameCompleteError");
        }

        @Test
        void sendDuplicateInvitation_returnsAlreadyInvitedError() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-dup");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-dup");
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            sendInvitation(ownerTester, gameId, inviteeId);

            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: %d }) {
                                __typename
                                ... on AlreadyInvitedError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId, inviteeId))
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

        private static final String OWNER_SUB = "inv-accept-owner";
        private static final String INVITEE_SUB = "inv-accept-invitee";

        @Test
        void inviteeAcceptsInvitation_statusChangesToAccepted() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB);
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, inviteeId);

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
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-np");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-np");
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, inviteeId);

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

        private static final String OWNER_SUB = "inv-decline-owner";
        private static final String INVITEE_SUB = "inv-decline-invitee";

        @Test
        void inviteeDeclines_invitationIsDeleted() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB);
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, inviteeId);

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
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-ri");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-ri");
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String firstInvitationId = sendInvitation(ownerTester, gameId, inviteeId);

            declineInvitation(inviteeTester, firstInvitationId);

            // Re-invite — service reuses the deleted record or creates a new one; either way it must succeed
            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: %d }) {
                                __typename
                                ... on SendGameInvitationResponse {
                                  invitation {
                                    id
                                    status
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, inviteeId))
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

        private static final String OWNER_SUB = "inv-cancel-owner";
        private static final String INVITEE_SUB = "inv-cancel-invitee";

        @Test
        void ownerCancels_statusChangesToCancelled() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB);
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, inviteeId);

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
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-ri");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-ri");
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String firstInvitationId = sendInvitation(ownerTester, gameId, inviteeId);
            cancelInvitation(ownerTester, firstInvitationId);

            // Re-invite — must succeed and return PENDING
            String secondInvitationId = ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: %d }) {
                                ... on SendGameInvitationResponse {
                                  invitation { id status }
                                }
                              }
                            }
                            """.formatted(gameId, inviteeId))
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

        private static final String OWNER_SUB = "inv-priv-owner";
        private static final String UNINVITED_SUB = "inv-priv-uninvited";
        private static final String INVITEE_SUB = "inv-priv-invitee";

        @Test
        void uninvitedUserCannotSeePrivateGame() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester uninvitedTester = authenticatedTester(UNINVITED_SUB);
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
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-p");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-p");
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createPrivateGame(ownerTester);
            sendInvitation(ownerTester, gameId, inviteeId);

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
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-a");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-a");
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createPrivateGame(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, inviteeId);
            acceptInvitation(inviteeTester, invitationId);

            // Get the invitee's user ID
            String userId = getCurrentUserId(inviteeTester).toString();

            // Invitee can self-join the private game as an individual participant
            inviteeTester
                    .document("""
                            mutation {
                              addGameParticipant(input: { individual: {
                                gameId: %s,
                                userId: %s
                              }}) {
                                __typename
                                ... on AddGameParticipantResponse {
                                  participant {
                                    id
                                  }
                                }
                              }
                            }
                            """.formatted(gameId, userId))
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

        private static final String OWNER_SUB = "inv-filter-owner";
        private static final String INVITEE_SUB = "inv-filter-invitee";

        @Test
        void invitedToMe_returnsOnlyGamesWithPendingInvitations() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB);
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            sendInvitation(ownerTester, gameId, inviteeId);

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
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-mg");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-mg");
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            // Create a game and invite the invitee
            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            sendInvitation(ownerTester, gameId, inviteeId);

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

        private static final String OWNER_SUB = "inv-notif-owner";
        private static final String INVITEE_SUB = "inv-notif-invitee";

        @Test
        void sendingInvitation_createsGameInvitationReceivedNotificationForInvitee() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB);
            provisionUser(inviteeTester);
            Long ownerId = getCurrentUserId(ownerTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            sendInvitation(ownerTester, gameId, inviteeId);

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
                    .isEqualTo(String.valueOf(ownerId))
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

        private static final String OWNER_SUB = "inv-viewer-inv-owner";
        private static final String INVITEE_SUB = "inv-viewer-inv-invitee";

        @Test
        void viewerInvitation_returnsViewersInvitationWhenQueryingGame() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB);
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, inviteeId);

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
                    .isEqualTo(String.valueOf(inviteeId));
        }

        @Test
        void viewerInvitation_returnsNullWhenNoInvitation() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-n");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-n");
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

        private static final String OWNER_SUB = "inv-blocked-owner";
        private static final String BLOCKED_SUB = "inv-blocked-user";

        @Test
        void cannotInviteBlockedUser_returnsUserBlockedError() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester blockedTester = authenticatedTester(BLOCKED_SUB);
            provisionUser(blockedTester);
            Long blockedId = getCurrentUserId(blockedTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);

            // Owner blocks the user
            ownerTester
                    .document("""
                            mutation {
                              blockUser(input: { userId: %d }) {
                                ... on BlockUserResponse {
                                  userId
                                }
                              }
                            }
                            """.formatted(blockedId))
                    .execute()
                    .path("blockUser.userId")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(blockedId));

            // Attempt to invite the blocked user
            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: %d }) {
                                __typename
                                ... on UserBlockedError {
                                  message
                                }
                              }
                            }
                            """.formatted(gameId, blockedId))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("UserBlockedError");
        }
    }
}

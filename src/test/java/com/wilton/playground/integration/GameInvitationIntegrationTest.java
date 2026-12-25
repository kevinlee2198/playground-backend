package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GameInvitationIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final long UNKNOWN_USER_ID = 999_999_999L;

    @Test
    void aBatchWithEveryKindOfPerson_invitesSomeAndNamesTheOthers() {
        Account owner = account("inv-batch-owner");
        Account newcomer = account("inv-batch-newcomer");
        Account invited = account("inv-batch-invited");
        Account blocked = account("inv-batch-blocked");
        Account player = account("inv-batch-player");
        Account editor = account("inv-batch-editor");
        String gameId = createTennisSinglesGameAndGetId(owner.tester());
        String openInvitationId = sendInvitation(owner.tester(), gameId, invited.id());
        block(blocked, owner);
        assertThat(mutationTypename(
                        player,
                        "addGameParticipant(input: { individual: { gameId: %s, userId: %d } })"
                                .formatted(gameId, player.id())))
                .isEqualTo("AddGameParticipantResponse");
        assertThat(mutationTypename(
                        owner, "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, editor.id())))
                .isEqualTo("AddGameEditorResponse");
        awaitNotificationCount(invited.tester(), 1);
        long before = gameRevision(owner.tester(), gameId);

        Map<String, Object> answer = sendInvitations(
                owner,
                gameId,
                blocked.id(),
                newcomer.id(),
                UNKNOWN_USER_ID,
                invited.id(),
                player.id(),
                owner.id(),
                newcomer.id(),
                editor.id(),
                UNKNOWN_USER_ID);

        assertThat(answer)
                .containsEntry("__typename", "SendGameInvitationsResponse")
                .containsEntry("notInvited", asIds(blocked.id(), UNKNOWN_USER_ID, player.id(), owner.id(), editor.id()))
                .containsEntry(
                        "invitations",
                        List.of(
                                openInvitation(openInvitationIdOf(gameId, newcomer), newcomer),
                                openInvitation(openInvitationId, invited)));
        assertThat(invitationRows(gameId)).isEqualTo(2);
        assertThat(gameRevision(owner.tester(), gameId)).isEqualTo(before + 1);
        awaitEventPublicationsCompleted();
        assertThat(jdbcTemplate.queryForList(
                        "SELECT user_id FROM notification WHERE template = 'GAME_INVITATION_RECEIVED'", Long.class))
                .containsExactlyInAnyOrder(invited.id(), newcomer.id());
    }

    @Test
    void aBlockedPersonWithAnOpenInvitation_isAnsweredLikeAnyoneElseWhoHasOne() {
        Account owner = account("inv-open-owner");
        Account blocked = account("inv-open-blocked");
        String gameId = createTennisSinglesGameAndGetId(owner.tester());
        String invitationId = sendInvitation(owner.tester(), gameId, blocked.id());
        block(blocked, owner);

        assertThat(sendInvitation(owner.tester(), gameId, blocked.id())).isEqualTo(invitationId);
        assertThat(sendInvitations(owner, gameId, blocked.id()))
                .containsEntry("notInvited", List.of())
                .containsEntry("invitations", List.of(openInvitation(invitationId, blocked)));
    }

    @Test
    void acceptingTwice_worksOnce() {
        Account owner = account("inv-twice-owner");
        Account invitee = account("inv-twice-invitee");
        String gameId = createTennisSinglesGameAndGetId(owner.tester());
        String invitationId = sendInvitation(owner.tester(), gameId, invitee.id());
        long before = gameRevision(owner.tester(), gameId);

        Map<String, Object> first = accept(invitee, invitationId);
        Map<String, Object> second = accept(invitee, invitationId);

        assertThat(first).containsEntry("__typename", "AcceptGameInvitationResponse");
        assertThat(second).isEqualTo(first);
        assertThat(gameRevision(owner.tester(), gameId)).isEqualTo(before + 1);
    }

    private static Map<String, Object> accept(Account invitee, String invitationId) {
        return mutation(
                invitee,
                "acceptGameInvitation(input: { invitationId: %s })".formatted(invitationId),
                "... on AcceptGameInvitationResponse { invitation { id status } }");
    }

    private static Map<String, Object> sendInvitations(Account sender, String gameId, Long... userIds) {
        return mutation(
                sender,
                "sendGameInvitations(input: { gameId: %s, userIds: [%s] })"
                        .formatted(gameId, String.join(", ", asIds(userIds))),
                "... on SendGameInvitationsResponse { invitations { id status invitee { id } } notInvited }");
    }

    private static List<String> asIds(Long... userIds) {
        return Stream.of(userIds).map(String::valueOf).toList();
    }

    private static Map<String, Object> openInvitation(String id, Account invitee) {
        return Map.of(
                "id",
                id,
                "status",
                "PENDING",
                "invitee",
                Map.of("id", invitee.id().toString()));
    }

    private void awaitEventPublicationsCompleted() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(50))
                .until(() -> jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM event_publication WHERE completion_date IS NULL", Long.class)
                        == 0L);
    }

    private String openInvitationIdOf(String gameId, Account invitee) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM game_invitation WHERE game_id = ? AND invitee_id = ? AND status = 'PENDING'",
                String.class,
                Long.parseLong(gameId),
                invitee.id());
    }

    private int invitationRows(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game_invitation WHERE game_id = ?", Integer.class, Long.parseLong(gameId));
    }

    private String createPrivateGame(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { tennis: {
                            requestId: "%s",
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: SINGLES },
                            visibility: PRIVATE
                          }}) {
                            ... on CreateGameResponse {
                              game { id }
                            }
                          }
                        }
                        """.formatted(UUID.randomUUID()))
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
        void sendInvitationToNonExistentUser_isRefused() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-nf");

            String gameId = createTennisSinglesGameAndGetId(ownerTester);

            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: 999999 }) {
                                __typename
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("RefusedError");
        }

        @Test
        void sendInvitationToCompleteGame_isRefused() {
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
                              }
                            }
                            """.formatted(gameId, inviteeId))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("RefusedError");
        }

        @Test
        void sendInvitationToFinalizedGame_isRefused() {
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
                              }
                            }
                            """.formatted(gameId, inviteeId))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("RefusedError");
        }

        @Test
        void sendDuplicateInvitation_answersWithTheSameInvitation() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-dup");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-dup");
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, inviteeId);

            assertThat(sendInvitation(ownerTester, gameId, inviteeId)).isEqualTo(invitationId);
        }
    }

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
        void acceptCancelledInvitation_isRefused() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-np");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-np");
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, inviteeId);

            cancelInvitation(ownerTester, invitationId);

            inviteeTester
                    .document("""
                            mutation {
                              acceptGameInvitation(input: { invitationId: %s }) {
                                __typename
                              }
                            }
                            """.formatted(invitationId))
                    .execute()
                    .path("acceptGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("RefusedError");
        }
    }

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

            inviteeTester
                    .document("""
                            mutation {
                              acceptGameInvitation(input: { invitationId: %s }) {
                                __typename
                              }
                            }
                            """.formatted(invitationId))
                    .execute()
                    .path("acceptGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("RefusedError");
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

            String userId = getCurrentUserId(inviteeTester).toString();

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

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            sendInvitation(ownerTester, gameId, inviteeId);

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

        @Test
        void invitationToPrivateGame_reachedFromNotification_gameShownUntilCancelled() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB + "-c");
            HttpGraphQlTester inviteeTester = authenticatedTester(INVITEE_SUB + "-c");
            provisionUser(inviteeTester);
            Long inviteeId = getCurrentUserId(inviteeTester);
            String notifications = """
                    query {
                      notifications(first: 10) {
                        edges {
                          node {
                            ... on GameInvitationReceivedNotification {
                              game { id }
                              invitation { id status game { id } }
                            }
                          }
                        }
                      }
                    }
                    """;

            String gameId = createPrivateGame(ownerTester);
            String invitationId = sendInvitation(ownerTester, gameId, inviteeId);
            awaitNotificationCount(inviteeTester, 1);
            inviteeTester
                    .document(notifications)
                    .execute()
                    .path("notifications.edges[0].node.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("notifications.edges[0].node.invitation.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId);
            cancelInvitation(ownerTester, invitationId);

            inviteeTester
                    .document(notifications)
                    .execute()
                    .path("notifications.edges[0].node.game")
                    .valueIsNull()
                    .path("notifications.edges[0].node.invitation.id")
                    .entity(String.class)
                    .isEqualTo(invitationId)
                    .path("notifications.edges[0].node.invitation.status")
                    .entity(String.class)
                    .isEqualTo("CANCELLED")
                    .path("notifications.edges[0].node.invitation.game")
                    .valueIsNull();
        }
    }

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

    @Nested
    class BlockedUser {

        private static final String OWNER_SUB = "inv-blocked-owner";
        private static final String BLOCKED_SUB = "inv-blocked-user";

        @Test
        void invitingABlockedUser_isRefused() {
            HttpGraphQlTester ownerTester = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester blockedTester = authenticatedTester(BLOCKED_SUB);
            provisionUser(blockedTester);
            Long blockedId = getCurrentUserId(blockedTester);

            String gameId = createTennisSinglesGameAndGetId(ownerTester);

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

            ownerTester
                    .document("""
                            mutation {
                              sendGameInvitation(input: { gameId: %s, userId: %d }) {
                                __typename
                              }
                            }
                            """.formatted(gameId, blockedId))
                    .execute()
                    .path("sendGameInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("RefusedError");
        }
    }
}

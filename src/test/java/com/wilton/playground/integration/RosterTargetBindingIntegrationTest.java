package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * A caller who is not the game's owner, an editor, or an admin of its league or group may add or remove only
 * themselves: the self-join and self-remove rules bind the added or removed account to the caller. Real Cerbos.
 */
class RosterTargetBindingIntegrationTest extends AbstractIntegrationTest {

    private record Account(HttpGraphQlTester tester, String id) {}

    private Account owner;
    private Account stranger;
    private Account other;

    @BeforeEach
    void provisionAccounts() {
        owner = account("rtb-owner");
        stranger = account("rtb-stranger");
        other = account("rtb-other");
    }

    @Nested
    class TeamAdds {

        private String gameId;
        private String teamId;

        @BeforeEach
        void createPublicGameWithOneEmptyTeam() {
            gameId = createBasketballGame("PUBLIC");
            teamId = createTeam(gameId);
        }

        /** Guard. */
        @Test
        void stranger_addsSelf_publicGame_succeeds() {
            addUser(stranger, teamId, stranger.id())
                    .path("addUserToTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("AddUserToTeamInstanceResponse");
            assertThat(roster(gameId)).containsExactly(stranger.id());
        }

        @Test
        void stranger_addsAnotherAccount_publicGame_isForbidden() {
            assertForbidden(addUser(stranger, teamId, other.id()));
            assertThat(roster(gameId)).isEmpty();
        }

        @Test
        void stranger_addUsersSelfAndAnother_isForbidden_nothingAdded() {
            assertForbidden(addUsers(stranger, teamId, stranger.id(), other.id()));
            assertThat(roster(gameId)).isEmpty();
        }

        /** Was BAD_REQUEST: the empty list passed the self-join rule, then failed the input check. */
        @Test
        void stranger_addUsersWithEmptyList_isForbidden() {
            assertForbidden(addUsers(stranger, teamId));
            assertThat(roster(gameId)).isEmpty();
        }

        /** Guard. */
        @Test
        void acceptedInvitee_addsSelf_privateGame_succeeds() {
            String privateGameId = createBasketballGame("PRIVATE");
            String privateTeamId = createTeam(privateGameId);
            Account invitee = acceptedInvitee("rtb-invitee", privateGameId);

            addUser(invitee, privateTeamId, invitee.id())
                    .path("addUserToTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("AddUserToTeamInstanceResponse");
            assertThat(roster(privateGameId)).containsExactly(invitee.id());
        }

        @Test
        void acceptedInvitee_addsAnotherAccount_privateGame_isForbidden() {
            String privateGameId = createBasketballGame("PRIVATE");
            String privateTeamId = createTeam(privateGameId);
            Account invitee = acceptedInvitee("rtb-invitee", privateGameId);

            assertForbidden(addUser(invitee, privateTeamId, other.id()));
            assertThat(roster(privateGameId)).isEmpty();
        }

        @Test
        void acceptedInvitee_addsAnotherAccount_protectedGame_isForbidden() {
            String protectedGameId = createBasketballGame("PROTECTED");
            String protectedTeamId = createTeam(protectedGameId);
            Account invitee = acceptedInvitee("rtb-invitee", protectedGameId);

            assertForbidden(addUser(invitee, protectedTeamId, other.id()));
            assertThat(roster(protectedGameId)).isEmpty();
        }

        /** Guard. */
        @Test
        void owner_addsAnotherAccount_succeeds() {
            addUser(owner, teamId, other.id())
                    .path("addUserToTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("AddUserToTeamInstanceResponse");
            assertThat(roster(gameId)).containsExactly(other.id());
        }

        /** Guard. */
        @Test
        void editor_addUsersTwoOthers_succeeds() {
            Account editor = editor("rtb-editor", gameId);

            addUsers(editor, teamId, stranger.id(), other.id())
                    .path("addUsersToTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("AddUsersToTeamInstanceResponse");
            assertThat(roster(gameId)).containsExactlyInAnyOrder(stranger.id(), other.id());
        }
    }

    @Nested
    class IndividualAdds {

        private String gameId;

        @BeforeEach
        void createPublicSinglesGame() {
            gameId = createTennisSinglesGameAndGetId(owner.tester());
        }

        /** Guard. */
        @Test
        void stranger_addsSelf_publicGame_succeeds() {
            addIndividual(stranger, gameId, stranger.id())
                    .path("addGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameParticipantResponse");
            assertThat(individuals(gameId)).containsExactly(stranger.id());
        }

        @Test
        void stranger_addsAnotherAccount_publicGame_isForbidden_noRow() {
            assertForbidden(addIndividual(stranger, gameId, other.id()));
            assertThat(individuals(gameId)).isEmpty();
        }

        @Test
        void stranger_addGameParticipantsAnother_isForbidden_noRow() {
            assertForbidden(addIndividuals(stranger, gameId, other.id()));
            assertThat(individuals(gameId)).isEmpty();
        }

        @Test
        void acceptedInvitee_addsAnotherAccount_privateGame_isForbidden() {
            String privateGameId = createTennisSinglesGame("PRIVATE");
            Account invitee = acceptedInvitee("rtb-invitee", privateGameId);

            assertForbidden(addIndividual(invitee, privateGameId, other.id()));
            assertThat(individuals(privateGameId)).isEmpty();
        }

        @Test
        void acceptedInvitee_addsAnotherAccount_protectedGame_isForbidden() {
            String protectedGameId = createTennisSinglesGame("PROTECTED");
            Account invitee = acceptedInvitee("rtb-invitee", protectedGameId);

            assertForbidden(addIndividual(invitee, protectedGameId, other.id()));
            assertThat(individuals(protectedGameId)).isEmpty();
        }

        /** Guard. */
        @Test
        void owner_and_editor_addAnotherAccount_succeed() {
            Account editor = editor("rtb-editor", gameId);

            addIndividual(owner, gameId, other.id())
                    .path("addGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameParticipantResponse");
            addIndividual(editor, gameId, stranger.id())
                    .path("addGameParticipant.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGameParticipantResponse");
            assertThat(individuals(gameId)).containsExactlyInAnyOrder(other.id(), stranger.id());
        }
    }

    @Nested
    class TeamRemovals {

        private String gameId;
        private String teamId;
        private Account member;
        private Account teammate;

        @BeforeEach
        void ownerAddsMemberAndTeammateToOneTeam() {
            gameId = createBasketballGame("PUBLIC");
            teamId = createTeam(gameId);
            member = account("rtb-member");
            teammate = account("rtb-teammate");
            addUsers(owner, teamId, member.id(), teammate.id())
                    .path("addUsersToTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("AddUsersToTeamInstanceResponse");
        }

        /** Guard. */
        @Test
        void member_removesSelf_succeeds() {
            removeUser(member, teamId, member.id())
                    .path("removeUserFromTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("RemoveUserFromTeamInstanceResponse");
            assertThat(roster(gameId)).containsExactly(teammate.id());
        }

        @Test
        void member_removesTeammate_isForbidden_rosterUnchanged() {
            assertForbidden(removeUser(member, teamId, teammate.id()));
            assertThat(roster(gameId)).containsExactlyInAnyOrder(member.id(), teammate.id());
        }

        @Test
        void member_removeUsersIncludingTeammate_isForbidden_nobodyRemoved() {
            assertForbidden(removeUsers(member, teamId, member.id(), teammate.id()));
            assertThat(roster(gameId)).containsExactlyInAnyOrder(member.id(), teammate.id());
        }

        /** Guard. */
        @Test
        void member_removeUsersOnlySelf_succeeds() {
            removeUsers(member, teamId, member.id())
                    .path("removeUsersFromTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("RemoveUsersFromTeamInstanceResponse");
            assertThat(roster(gameId)).containsExactly(teammate.id());
        }

        /** Guard. */
        @Test
        void owner_and_editor_removeAnyone_succeed() {
            Account editor = editor("rtb-editor", gameId);

            removeUser(owner, teamId, member.id())
                    .path("removeUserFromTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("RemoveUserFromTeamInstanceResponse");
            removeUser(editor, teamId, teammate.id())
                    .path("removeUserFromTeamInstance.__typename")
                    .entity(String.class)
                    .isEqualTo("RemoveUserFromTeamInstanceResponse");
            assertThat(roster(gameId)).isEmpty();
        }

        /** Guard: the capability flags send the viewer as the target, so join and leave keep their meaning. */
        @Test
        void member_stillSeesViewerCanLeaveTrue_andJoinTrueForAStranger() {
            viewerCan(member, gameId)
                    .path("game.viewerCan.leave")
                    .entity(Boolean.class)
                    .isEqualTo(true);
            viewerCan(stranger, gameId)
                    .path("game.viewerCan.join")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /** FORBIDDEN at the top level, and no data. */
    private static void assertForbidden(GraphQlTester.Response response) {
        response.errors()
                .satisfy(errors -> assertThat(errors)
                        .extracting(error -> error.getExtensions().get("classification"))
                        .contains("FORBIDDEN"));
        response.path("$.data").valueIsNull();
    }

    private Account account(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Account(tester, getCurrentUserId(tester).toString());
    }

    private Account editor(String sub, String gameId) {
        Account editor = account(sub);
        owner.tester()
                .document("""
                        mutation { addGameEditor(input: { gameId: %s, userId: %s }) { __typename } }
                        """.formatted(gameId, editor.id()))
                .execute()
                .path("addGameEditor.__typename")
                .entity(String.class)
                .isEqualTo("AddGameEditorResponse");
        return editor;
    }

    /** An account the owner invited to {@code gameId}, which accepted. */
    private Account acceptedInvitee(String sub, String gameId) {
        Account invitee = account(sub);
        String invitationId = owner.tester()
                .document("""
                        mutation {
                          sendGameInvitation(input: { gameId: %s, userId: %s }) {
                            ... on SendGameInvitationResponse { invitation { id } }
                          }
                        }
                        """.formatted(gameId, invitee.id()))
                .execute()
                .path("sendGameInvitation.invitation.id")
                .entity(String.class)
                .get();
        invitee.tester()
                .document("""
                        mutation {
                          acceptGameInvitation(input: { invitationId: %s }) {
                            ... on AcceptGameInvitationResponse { invitation { status } }
                          }
                        }
                        """.formatted(invitationId))
                .execute()
                .path("acceptGameInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
        return invitee;
    }

    private String createBasketballGame(String visibility) {
        return owner.tester()
                .document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: FIVE_ON_FIVE },
                            visibility: %s
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(visibility))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String createTennisSinglesGame(String visibility) {
        return owner.tester()
                .document("""
                        mutation {
                          createGame(input: { tennis: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: SINGLES },
                            visibility: %s
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(visibility))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    /** One empty team on {@code gameId}, made by the owner. */
    private String createTeam(String gameId) {
        return owner.tester()
                .document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { gameId: %s, name: "Team" } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
    }

    private static GraphQlTester.Response addUser(Account caller, String teamId, String userId) {
        return caller.tester().document("""
                        mutation {
                          addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s }) { __typename }
                        }
                        """.formatted(teamId, userId)).execute();
    }

    private static GraphQlTester.Response addUsers(Account caller, String teamId, String... userIds) {
        return caller.tester()
                .document("""
                        mutation {
                          addUsersToTeamInstance(input: { teamInstanceId: %s, userIds: [%s] }) { __typename }
                        }
                        """.formatted(teamId, String.join(", ", userIds)))
                .execute();
    }

    private static GraphQlTester.Response removeUser(Account caller, String teamId, String userId) {
        return caller.tester().document("""
                        mutation {
                          removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s }) { __typename }
                        }
                        """.formatted(teamId, userId)).execute();
    }

    private static GraphQlTester.Response removeUsers(Account caller, String teamId, String... userIds) {
        return caller.tester()
                .document("""
                        mutation {
                          removeUsersFromTeamInstance(input: { teamInstanceId: %s, userIds: [%s] }) { __typename }
                        }
                        """.formatted(teamId, String.join(", ", userIds)))
                .execute();
    }

    private static GraphQlTester.Response addIndividual(Account caller, String gameId, String userId) {
        return caller.tester().document("""
                        mutation {
                          addGameParticipant(input: { individual: { gameId: %s, userId: %s } }) { __typename }
                        }
                        """.formatted(gameId, userId)).execute();
    }

    private static GraphQlTester.Response addIndividuals(Account caller, String gameId, String... userIds) {
        return caller.tester()
                .document("""
                        mutation {
                          addGameParticipants(input: { individuals: { gameId: %s, userIds: [%s] } }) { __typename }
                        }
                        """.formatted(gameId, String.join(", ", userIds)))
                .execute();
    }

    private static GraphQlTester.Response viewerCan(Account viewer, String gameId) {
        return viewer.tester().document("""
                        query { game(id: %s) { viewerCan { join leave } } }
                        """.formatted(gameId)).execute();
    }

    /** The user ids on the game's only team, as the owner reads them. */
    private List<String> roster(String gameId) {
        return owner.tester()
                .document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) {
                              edges { node { ... on TeamInstance { roster { id } } } }
                            }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[0].node.roster[*].id")
                .entityList(String.class)
                .get();
    }

    /** The user ids of the game's individual participants, as the owner reads them. */
    private List<String> individuals(String gameId) {
        return owner.tester()
                .document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) {
                              edges { node { ... on IndividualParticipant { participant { ... on User { id } } } } }
                            }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[*].node.participant.id")
                .entityList(String.class)
                .get();
    }
}

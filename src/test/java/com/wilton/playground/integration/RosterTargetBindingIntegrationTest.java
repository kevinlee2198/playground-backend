package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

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

        @Test
        void stranger_addsSelf_publicGame_succeeds() {
            assertTypename(
                    addUser(stranger, teamId, stranger.id()), "addUserToTeamInstance", "AddUserToTeamInstanceResponse");
            assertThat(roster(gameId)).containsExactly(stranger.id());
        }

        @Test
        void stranger_addsAnotherAccount_publicGame_isRefused() {
            assertRefusedError(addUser(stranger, teamId, other.id()));
            assertThat(roster(gameId)).isEmpty();
        }

        @Test
        void acceptedInvitee_addsSelf_privateGame_succeeds() {
            String privateGameId = createBasketballGame("PRIVATE");
            String privateTeamId = createTeam(privateGameId);
            Account invitee = acceptedInvitee("rtb-invitee", privateGameId);

            assertTypename(
                    addUser(invitee, privateTeamId, invitee.id()),
                    "addUserToTeamInstance",
                    "AddUserToTeamInstanceResponse");
            assertThat(roster(privateGameId)).containsExactly(invitee.id());
        }

        @Test
        void acceptedInvitee_addsAnotherAccount_privateGame_isRefused() {
            String privateGameId = createBasketballGame("PRIVATE");
            String privateTeamId = createTeam(privateGameId);
            Account invitee = acceptedInvitee("rtb-invitee", privateGameId);

            assertRefusedError(addUser(invitee, privateTeamId, other.id()));
            assertThat(roster(privateGameId)).isEmpty();
        }

        @Test
        void acceptedInvitee_addsAnotherAccount_protectedGame_isRefused() {
            String protectedGameId = createBasketballGame("PROTECTED");
            String protectedTeamId = createTeam(protectedGameId);
            Account invitee = acceptedInvitee("rtb-invitee", protectedGameId);

            assertRefusedError(addUser(invitee, protectedTeamId, other.id()));
            assertThat(roster(protectedGameId)).isEmpty();
        }

        @Test
        void owner_addsAnotherAccount_succeeds() {
            assertTypename(
                    addUser(owner, teamId, other.id()), "addUserToTeamInstance", "AddUserToTeamInstanceResponse");
            assertThat(roster(gameId)).containsExactly(other.id());
        }

        @Test
        void editor_addsAnotherAccount_succeeds() {
            Account editor = editor("rtb-editor", gameId);

            assertTypename(
                    addUser(editor, teamId, other.id()), "addUserToTeamInstance", "AddUserToTeamInstanceResponse");
            assertThat(roster(gameId)).containsExactly(other.id());
        }
    }

    @Nested
    class IndividualAdds {

        private String gameId;

        @BeforeEach
        void createPublicSinglesGame() {
            gameId = createTennisSinglesGameAndGetId(owner.tester());
        }

        @Test
        void stranger_addsSelf_publicGame_succeeds() {
            assertTypename(
                    addIndividual(stranger, gameId, stranger.id()), "addGameParticipant", "AddGameParticipantResponse");
            assertThat(individuals(gameId)).containsExactly(stranger.id());
        }

        @Test
        void stranger_addsAnotherAccount_publicGame_isRefused_noRow() {
            assertRefusedError(addIndividual(stranger, gameId, other.id()));
            assertThat(individuals(gameId)).isEmpty();
        }

        @Test
        void acceptedInvitee_addsAnotherAccount_privateGame_isRefused() {
            String privateGameId = createTennisSinglesGame("PRIVATE");
            Account invitee = acceptedInvitee("rtb-invitee", privateGameId);

            assertRefusedError(addIndividual(invitee, privateGameId, other.id()));
            assertThat(individuals(privateGameId)).isEmpty();
        }

        @Test
        void acceptedInvitee_addsAnotherAccount_protectedGame_isRefused() {
            String protectedGameId = createTennisSinglesGame("PROTECTED");
            Account invitee = acceptedInvitee("rtb-invitee", protectedGameId);

            assertRefusedError(addIndividual(invitee, protectedGameId, other.id()));
            assertThat(individuals(protectedGameId)).isEmpty();
        }

        @Test
        void owner_and_editor_addAnotherAccount_succeed() {
            Account editor = editor("rtb-editor", gameId);

            assertTypename(
                    addIndividual(owner, gameId, other.id()), "addGameParticipant", "AddGameParticipantResponse");
            assertTypename(
                    addIndividual(editor, gameId, stranger.id()), "addGameParticipant", "AddGameParticipantResponse");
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
            for (Account player : List.of(member, teammate)) {
                assertTypename(
                        addUser(owner, teamId, player.id()), "addUserToTeamInstance", "AddUserToTeamInstanceResponse");
            }
        }

        @Test
        void member_removesSelf_succeeds() {
            assertTypename(
                    removeUser(member, teamId, member.id()),
                    "removeUserFromTeamInstance",
                    "RemoveUserFromTeamInstanceResponse");
            assertThat(roster(gameId)).containsExactly(teammate.id());
        }

        @Test
        void member_removesTeammate_isRefused_rosterUnchanged() {
            assertRefusedError(removeUser(member, teamId, teammate.id()));
            assertThat(roster(gameId)).containsExactlyInAnyOrder(member.id(), teammate.id());
        }

        @Test
        void member_removeUsersIncludingTeammate_isRefused_nobodyRemoved() {
            assertRefusedError(removeUsers(member, teamId, member.id(), teammate.id()));
            assertThat(roster(gameId)).containsExactlyInAnyOrder(member.id(), teammate.id());
        }

        @Test
        void member_removeUsersOnlySelf_succeeds() {
            assertTypename(
                    removeUsers(member, teamId, member.id()),
                    "removeUsersFromTeamInstance",
                    "RemoveUsersFromTeamInstanceResponse");
            assertThat(roster(gameId)).containsExactly(teammate.id());
        }

        @Test
        void owner_and_editor_removeAnyone_succeed() {
            Account editor = editor("rtb-editor", gameId);

            assertTypename(
                    removeUser(owner, teamId, member.id()),
                    "removeUserFromTeamInstance",
                    "RemoveUserFromTeamInstanceResponse");
            assertTypename(
                    removeUser(editor, teamId, teammate.id()),
                    "removeUserFromTeamInstance",
                    "RemoveUserFromTeamInstanceResponse");
            assertThat(roster(gameId)).isEmpty();
        }

        @Test
        void member_mayLeave_andAStrangerMayJoinTheTeam() {
            member.tester()
                    .document("query { game(id: %s) { can(action: LEAVE) } }".formatted(gameId))
                    .execute()
                    .path("game.can")
                    .entity(Boolean.class)
                    .isEqualTo(true);
            stranger.tester()
                    .document("""
                            query {
                              game(id: %s) {
                                participants(first: 10) { edges { node { ... on TeamInstance { can(action: JOIN) } } } }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.participants.edges[*].node.can")
                    .entityList(Boolean.class)
                    .containsExactly(true);
        }
    }

    private static void assertTypename(GraphQlTester.Response response, String field, String typename) {
        response.path(field + ".__typename").entity(String.class).isEqualTo(typename);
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

    private Account acceptedInvitee(String sub, String gameId) {
        Account invitee = account(sub);
        String invitationId = owner.tester()
                .document("""
                        mutation {
                          sendGameInvitations(input: { gameId: %s, userIds: [%s] }) {
                            ... on SendGameInvitationsResponse { invitations { id } }
                          }
                        }
                        """.formatted(gameId, invitee.id()))
                .execute()
                .path("sendGameInvitations.invitations[0].id")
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
                            requestId: "%s",
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            metadata: { format: FIVE_ON_FIVE },
                            visibility: %s
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), visibility))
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
                            requestId: "%s",
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            metadata: { format: SINGLES },
                            visibility: %s
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), visibility))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String createTeam(String gameId) {
        return owner.tester()
                .document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { requestId: "%s", gameId: %s, name: "Team" } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId))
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

    private List<String> roster(String gameId) {
        return owner.tester()
                .document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) {
                              edges { node { ... on TeamInstance { roster { ... on User { id } } } } }
                            }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[0].node.roster[*].id")
                .entityList(String.class)
                .get();
    }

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

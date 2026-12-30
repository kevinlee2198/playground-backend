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
            assertAdded(addUser(stranger, teamId, stranger.id()));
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

            assertAdded(addUser(invitee, privateTeamId, invitee.id()));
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
            assertAdded(addUser(owner, teamId, other.id()));
            assertThat(roster(gameId)).containsExactly(other.id());
        }

        @Test
        void editor_addsAnotherAccount_succeeds() {
            Account editor = editor("rtb-editor", gameId);

            assertAdded(addUser(editor, teamId, other.id()));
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
            assertAdded(addIndividual(stranger, gameId, stranger.id()));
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

            assertAdded(addIndividual(owner, gameId, other.id()));
            assertAdded(addIndividual(editor, gameId, stranger.id()));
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
                assertAdded(addUser(owner, teamId, player.id()));
            }
        }

        @Test
        void member_removesSelf_succeeds() {
            assertRemoved(remove(member, teamId, member.id()));
            assertThat(roster(gameId)).containsExactly(teammate.id());
        }

        @Test
        void member_removesTeammate_isRefused_rosterUnchanged() {
            assertRefusedError(remove(member, teamId, teammate.id()));
            assertThat(roster(gameId)).containsExactlyInAnyOrder(member.id(), teammate.id());
        }

        @Test
        void member_removesSelfAndTeammate_isRefused_nobodyRemoved() {
            assertRefusedError(remove(member, teamId, member.id(), teammate.id()));
            assertThat(roster(gameId)).containsExactlyInAnyOrder(member.id(), teammate.id());
        }

        @Test
        void owner_and_editor_removeAnyone_succeed() {
            Account editor = editor("rtb-editor", gameId);

            assertRemoved(remove(owner, teamId, member.id()));
            assertRemoved(remove(editor, teamId, teammate.id()));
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
                    .document("query { game(id: %s) { sides { can(action: JOIN) } } }".formatted(gameId))
                    .execute()
                    .path("game.sides[*].can")
                    .entityList(Boolean.class)
                    .containsExactly(true);
        }
    }

    private static void assertAdded(GraphQlTester.Response response) {
        response.path("addAthlete.__typename").entity(String.class).isEqualTo(RosterMutations.ATHLETE_ADDED);
    }

    private static void assertRemoved(GraphQlTester.Response response) {
        response.path("removeAthletes.__typename").entity(String.class).isEqualTo(RosterMutations.ATHLETES_REMOVED);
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
                          createGame(input: {
                            requestId: "%s", sport: { basketball: { format: FIVE_ON_FIVE } },
                            localStart: "2036-04-01T18:00", timeZone: "UTC",
                            visibility: %s
                          }) {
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
                          createGame(input: {
                            requestId: "%s", sport: { tennis: { format: SINGLES } },
                            localStart: "2036-04-01T18:00", timeZone: "UTC",
                            visibility: %s
                          }) {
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
        return RosterMutations.sideFrom(owner.tester(), RosterMutations.addSide(gameId, "Team"));
    }

    private GraphQlTester.Response addUser(Account caller, String teamId, String userId) {
        return called(caller, rosters.addToTeam(teamId, userId));
    }

    private GraphQlTester.Response remove(Account caller, String teamId, Object... userIds) {
        return called(caller, rosters.takeOff(teamId, userIds));
    }

    private static GraphQlTester.Response addIndividual(Account caller, String gameId, String userId) {
        return called(caller, RosterMutations.addToSingles(gameId, userId));
    }

    private static GraphQlTester.Response called(Account caller, String call) {
        return caller.tester()
                .document("mutation { %s { __typename } }".formatted(call))
                .execute();
    }

    private List<String> roster(String gameId) {
        return accountsOn(gameId, "game.sides[0]");
    }

    private List<String> individuals(String gameId) {
        return accountsOn(gameId, "game.sides[*]");
    }

    private List<String> accountsOn(String gameId, String sides) {
        return owner.tester()
                .document(RosterQueries.ofGame(gameId, RosterQueries.ATHLETES))
                .execute()
                .path(sides + ".athletes[*].person.user.id")
                .entityList(String.class)
                .get();
    }
}

package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.GraphQlResponse;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class RosterRemovalNonReaderIntegrationTest extends AbstractIntegrationTest {

    private static final String MUTATION = "removeUsersFromTeamInstance";
    private static final String TEAM_NAME = "Hidden Huddle";
    private static final String TEAM_DESCRIPTION = "Back door plays";
    private static final String GUEST_NAME = "Quiet Ringer";
    private static final String PLAYER_USERNAME = "rr-roster-player";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester player;
    private HttpGraphQlTester stranger;
    private String playerId;

    @BeforeEach
    void provisionAccounts() {
        owner = provisionedTester("rr-owner");
        player = provisionedTester(PLAYER_USERNAME);
        stranger = provisionedTester("rr-stranger");
        playerId = String.valueOf(getCurrentUserId(player));
    }

    @Test
    void stranger_emptyList_onAPrivateGamesTeam_getsTheSameAnswerAsANonEmptyList() {
        String teamId = rosteredTeamOn(createBasketballGame("PRIVATE"));

        assertRefused(removeUsers(stranger, teamId, playerId));
        assertRefused(removeUsers(stranger, teamId));
        assertThat(rosterUserIds(teamId)).containsExactly(Long.parseLong(playerId));
    }

    @Test
    void stranger_missingTeam_getsTheSameAnswerAsForAPrivateGamesTeam() {
        assertRefused(removeUsers(stranger, "999999999"));
        assertRefused(removeUsers(stranger, "999999999", playerId));
    }

    @Test
    void member_emptyList_stillReturnsTheTeam_removesNoOne() {
        String teamId = rosteredTeamOn(createBasketballGame("PRIVATE"));

        for (HttpGraphQlTester member : List.of(owner, player)) {
            assertReturnsTheWholeTeam(removeUsers(member, teamId), teamId);
        }
        assertThat(rosterUserIds(teamId)).containsExactly(Long.parseLong(playerId));
        assertThat(guestNames(teamId)).containsExactly(GUEST_NAME);
    }

    @Test
    void stranger_emptyList_onAPublicGamesTeam_returnsTheTeam() {
        String teamId = rosteredTeamOn(createBasketballGame("PUBLIC"));

        assertReturnsTheWholeTeam(removeUsers(stranger, teamId), teamId);
        assertThat(rosterUserIds(teamId)).containsExactly(Long.parseLong(playerId));
    }

    @Test
    void invitee_emptyList_onAPrivateGamesTeam_returnsTheTeam() {
        String gameId = createBasketballGame("PRIVATE");
        String teamId = rosteredTeamOn(gameId);
        HttpGraphQlTester pendingInvitee = provisionedTester("rr-pending");
        HttpGraphQlTester acceptedInvitee = provisionedTester("rr-accepted");
        sendGameInvitation(gameId, pendingInvitee);
        acceptGameInvitation(acceptedInvitee, sendGameInvitation(gameId, acceptedInvitee));

        for (HttpGraphQlTester invitee : List.of(pendingInvitee, acceptedInvitee)) {
            assertReturnsTheWholeTeam(removeUsers(invitee, teamId), teamId);
        }
        assertThat(rosterUserIds(teamId)).containsExactly(Long.parseLong(playerId));
    }

    private void assertReturnsTheWholeTeam(GraphQlResponse response, String teamId) {
        assertThat(response.getErrors()).isEmpty();
        assertThat(response.field(MUTATION).<Map<String, Object>>getValue())
                .isEqualTo(Map.of(
                        "__typename",
                        "RemoveUsersFromTeamInstanceResponse",
                        "teamInstance",
                        Map.of(
                                "id",
                                teamId,
                                "name",
                                TEAM_NAME,
                                "description",
                                TEAM_DESCRIPTION,
                                "roster",
                                List.of(Map.of("id", playerId, "username", PLAYER_USERNAME)),
                                "guests",
                                List.of(Map.of("displayName", GUEST_NAME)))));
    }

    private static void assertRefused(GraphQlResponse response) {
        assertThat(response.toMap())
                .isEqualTo(Map.of(
                        "data",
                        Map.of(MUTATION, Map.of("__typename", "RefusedError", "message", "This can't be done now"))));
    }

    private static GraphQlResponse removeUsers(HttpGraphQlTester caller, String teamId, String... userIds) {
        return caller.document("""
                        mutation { removeUsersFromTeamInstance(input: { teamInstanceId: %s, userIds: [%s] }) {
                          __typename
                          ... on Error { message }
                          ... on RemoveUsersFromTeamInstanceResponse {
                            teamInstance { id name description roster { ... on User { id username } } guests { displayName } }
                          }
                        } }
                        """.formatted(teamId, String.join(", ", userIds)))
                .execute()
                .returnResponse();
    }

    private String rosteredTeamOn(String gameId) {
        String teamId = owner.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: {
                            requestId: "%s", gameId: %s, name: "%s", description: "%s", userIds: [%s]
                          } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId, TEAM_NAME, TEAM_DESCRIPTION, playerId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
        owner.document("""
                        mutation {
                          addGuestToTeamInstance(input: { teamInstanceId: %s, displayName: "%s" }) { __typename }
                        }
                        """.formatted(teamId, GUEST_NAME))
                .execute()
                .path("addGuestToTeamInstance.__typename")
                .entity(String.class)
                .isEqualTo("AddGuestToTeamInstanceResponse");
        return teamId;
    }

    private String createBasketballGame(String visibility) {
        return owner.document("""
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

    private String sendGameInvitation(String gameId, HttpGraphQlTester invitee) {
        return owner.document("""
                        mutation {
                          sendGameInvitations(input: { gameId: %s, userIds: [%d] }) {
                            ... on SendGameInvitationsResponse { invitations { id } }
                          }
                        }
                        """.formatted(gameId, getCurrentUserId(invitee)))
                .execute()
                .path("sendGameInvitations.invitations[0].id")
                .entity(String.class)
                .get();
    }

    private static void acceptGameInvitation(HttpGraphQlTester invitee, String invitationId) {
        invitee.document("""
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
    }

    private List<Long> rosterUserIds(String teamId) {
        return jdbcTemplate.queryForList(
                "select user_id from team_instance_members where team_instance_id = ? order by user_id",
                Long.class,
                Long.parseLong(teamId));
    }

    private List<String> guestNames(String teamId) {
        return jdbcTemplate.queryForList(
                "select g.display_name from team_instance_guests tg join guest_participant g on g.id = tg.guest_participant_id"
                        + " where tg.team_instance_id = ?",
                String.class,
                Long.parseLong(teamId));
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}

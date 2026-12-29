package com.wilton.playground.integration;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LeagueReadAccessIntegrationTest extends AbstractIntegrationTest {

    private HttpGraphQlTester leagueAdmin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester orgAdmin;
    private HttpGraphQlTester stranger;
    private String orgId;
    private String publicLeagueId;
    private String hiddenLeagueId;

    @BeforeEach
    void setUpLeagues() {
        leagueAdmin = provisionedTester("read-league-admin");
        member = provisionedTester("read-member");
        orgAdmin = provisionedTester("read-org-admin");
        stranger = provisionedTester("read-stranger");

        orgId = new LeagueTestFixtures(leagueAdmin).createOrganization("Metro");
        publicLeagueId = createLeague("Open", "PUBLIC");
        hiddenLeagueId = createLeague("Hidden", "UNLISTED");

        leagueAdmin
                .document("""
                        mutation { addOrganizationAdmin(input: {
                          organizationId: "%s", recipient: { userId: "%d" }
                        }) { __typename } }
                        """.formatted(orgId, getCurrentUserId(orgAdmin)))
                .execute()
                .path("addOrganizationAdmin.__typename")
                .entity(String.class)
                .isEqualTo("AddOrganizationAdminResponse");

        String invitationId = leagueAdmin
                .document("""
                        mutation { sendInvitations(input: {
                          owner: { leagueId: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(hiddenLeagueId, getCurrentUserId(member)))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();
        member.document("""
                        mutation { acceptInvitation(input: { invitationId: %s }) {
                          ... on AcceptInvitationResponse { invitation { status } }
                        } }
                        """.formatted(invitationId))
                .execute()
                .path("acceptInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    @Test
    void unlistedLeague_onlyMembersAndOrgAdmins() {
        assertHidden(graphQlTester, hiddenLeagueId);
        assertHidden(stranger, hiddenLeagueId);
        assertVisible(member, hiddenLeagueId);
        assertVisible(orgAdmin, hiddenLeagueId);

        assertVisible(graphQlTester, publicLeagueId);
        assertVisible(stranger, publicLeagueId);
    }

    @Test
    void organizationLeagues_listsUnlistedOnlyToMembersAndOrgAdmins() {
        assertThat(organizationLeagueIds(graphQlTester)).containsExactly(publicLeagueId);
        assertThat(organizationLeagueIds(stranger)).containsExactly(publicLeagueId);
        assertThat(organizationLeagueIds(member)).containsExactly(hiddenLeagueId, publicLeagueId);
        assertThat(organizationLeagueIds(orgAdmin)).containsExactly(hiddenLeagueId, publicLeagueId);
    }

    @Test
    void publicGameInAnUnlistedLeague_hidesItsLeagueAndSeasonFromNonMembers() {
        String seasonId = new LeagueTestFixtures(leagueAdmin).createSeason(hiddenLeagueId);
        String gameId = leagueAdmin
                .document("""
                        mutation { createScheduledGame(input: {
                          leagueId: "%s", seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s",
                          localStart: "%s", visibility: PUBLIC
                        }) { ... on CreateScheduledGameResponse { game { id } } } }
                        """.formatted(
                                hiddenLeagueId,
                                seasonId,
                                createTeam(seasonId, "Reds"),
                                createTeam(seasonId, "Blues"),
                                LocalDateTime.now().plusDays(3)))
                .execute()
                .path("createScheduledGame.game.id")
                .entity(String.class)
                .get();

        for (GraphQlTester outsider : List.of(graphQlTester, stranger)) {
            gameContext(outsider, gameId)
                    .path("game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("game.league")
                    .valueIsNull()
                    .path("game.season")
                    .valueIsNull();
        }
        gameContext(member, gameId)
                .path("game.league.id")
                .entity(String.class)
                .isEqualTo(hiddenLeagueId)
                .path("game.season.id")
                .entity(String.class)
                .isEqualTo(seasonId);
    }

    @Test
    void aWriteToAnUnlistedLeague_byAStranger_isAnsweredLikeAWriteToNothing() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(leagueAdmin);
        String seasonId = leagues.createSeason(hiddenLeagueId);
        String teamId = leagues.createTeam(seasonId, "Reds");
        String playerId = leagues.createPlaceholderPlayer(hiddenLeagueId, "Alice");
        Map<String, String> targetByWrite = Map.ofEntries(
                entry("createLeaguePlaceholderPlayer(input: { leagueId: %s, displayName: \"Bob\" })", hiddenLeagueId),
                entry(
                        "createScheduledGame(input: { leagueId: %s, homeTeamId: 1, awayTeamId: 2, localStart: \"2036-04-01T18:00\" })",
                        hiddenLeagueId),
                entry("updateLeaguePlaceholderPlayer(input: { playerId: %s, displayName: \"Bob\" })", playerId),
                entry("deleteLeaguePlaceholderPlayer(playerId: %s)", playerId),
                entry("removeLeaguePlayer(input: { playerId: %s })", playerId),
                entry("addLeaguePlayerToTeam(input: { teamId: %s, playerId: 1 })", teamId),
                entry("removeLeaguePlayerFromTeam(input: { teamId: %s, playerId: 1 })", teamId),
                entry("swapLeagueTeamPlayer(input: { teamId: %s, fromPlayerId: 1, toPlayerId: 2 })", teamId),
                entry("createLeagueTeam(input: { seasonId: %s, name: \"Blues\" })", seasonId),
                entry("updateLeagueTeam(input: { teamId: %s, name: \"Blues\" })", teamId),
                entry("setLeagueTeamCaptain(input: { teamId: %s })", teamId),
                entry("deleteLeagueTeam(teamId: %s)", teamId),
                entry(
                        "copyTeamsFromPreviousSeason(input: { targetSeasonId: %s, sourceSeasonId: 999999999 })",
                        seasonId));

        assertSoftly(softly ->
                targetByWrite.forEach((write, target) -> softly.assertThat(answer(stranger, write.formatted(target)))
                        .as(write)
                        .isEqualTo(answer(stranger, write.formatted("999999999")))));
    }

    private static String answer(HttpGraphQlTester tester, String write) {
        return tester.document("mutation { %s { __typename } }".formatted(write))
                .execute()
                .path(write.substring(0, write.indexOf('(')) + ".__typename")
                .entity(String.class)
                .get();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private String createLeague(String name, String visibility) {
        return new LeagueTestFixtures(leagueAdmin).createLeague(orgId, name, visibility);
    }

    private String createTeam(String seasonId, String name) {
        return leagueAdmin
                .document("""
                        mutation { createLeagueTeam(input: { seasonId: "%s", name: "%s" }) {
                          ... on CreateLeagueTeamResponse { team { id } }
                        } }
                        """.formatted(seasonId, name))
                .execute()
                .path("createLeagueTeam.team.id")
                .entity(String.class)
                .get();
    }

    private static void assertVisible(GraphQlTester tester, String leagueId) {
        queryLeague(tester, leagueId).path("league.id").entity(String.class).isEqualTo(leagueId);
    }

    private static void assertHidden(GraphQlTester tester, String leagueId) {
        queryLeague(tester, leagueId).path("league").valueIsNull();
    }

    private static GraphQlTester.Response queryLeague(GraphQlTester tester, String leagueId) {
        return tester.document("query { league(idOrSlug: \"%s\") { id } }".formatted(leagueId))
                .execute();
    }

    private List<String> organizationLeagueIds(GraphQlTester tester) {
        return tester.document("""
                        query { organization(id: "%s") { leagues(first: 10) { edges { node { id } } } } }
                        """.formatted(orgId))
                .execute()
                .path("organization.leagues.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private static GraphQlTester.Response gameContext(GraphQlTester tester, String gameId) {
        return tester.document("query { game(id: \"%s\") { id league { id } season { id } } }".formatted(gameId))
                .execute();
    }
}

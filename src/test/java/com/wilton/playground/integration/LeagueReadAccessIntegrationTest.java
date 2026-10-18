package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * Every GraphQL path to a league enforces {@code league.yaml}'s read rule: PUBLIC → anyone; UNLISTED →
 * active members + admins of the owning org. Covers {@code league(idOrSlug)}, {@code Organization.leagues}
 * and {@code Game.league} / {@code Game.season}.
 */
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

        orgId = leagueAdmin
                .document("""
                        mutation { createOrganization(input: { name: "Metro" }) {
                          ... on CreateOrganizationResponse { organization { id } }
                        } }
                        """)
                .execute()
                .path("createOrganization.organization.id")
                .entity(String.class)
                .get();
        publicLeagueId = createLeague("Open", "PUBLIC");
        hiddenLeagueId = createLeague("Hidden", "UNLISTED");

        // A second org admin who belongs to neither league — reads only via the org_admin derived role.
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
    void unlistedLeague_byIdOrSlug_onlyMembersAndOrgAdmins() {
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
        String seasonId = leagueAdmin
                .document("""
                        mutation { createSeason(input: { leagueId: %s, name: "Spring" }) {
                          ... on CreateSeasonResponse { season { id } }
                        } }
                        """.formatted(hiddenLeagueId))
                .execute()
                .path("createSeason.season.id")
                .entity(String.class)
                .get();
        String gameId = leagueAdmin
                .document("""
                        mutation { createScheduledGame(input: {
                          leagueId: "%s", seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s",
                          startDate: "%s", visibility: PUBLIC
                        }) { ... on CreateScheduledGameResponse { game { id } } } }
                        """.formatted(
                                hiddenLeagueId,
                                seasonId,
                                createTeam(seasonId, "Reds"),
                                createTeam(seasonId, "Blues"),
                                Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)))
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

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private String createLeague(String name, String visibility) {
        return leagueAdmin
                .document("""
                        mutation { createLeague(input: {
                          organizationId: %s, name: "%s", sportType: BASKETBALL,
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } },
                          visibility: %s, timezone: "America/New_York"
                        }) { ... on CreateLeagueResponse { league { id } } } }
                        """.formatted(orgId, name, visibility))
                .execute()
                .path("createLeague.league.id")
                .entity(String.class)
                .get();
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
                        query { organization(idOrSlug: "%s") { leagues(first: 10) { edges { node { id } } } } }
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

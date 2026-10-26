package com.wilton.playground.integration;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * {@code Game.viewerGameRole} is the per-game management role (OWNER/EDITOR); {@code Game.viewerLeagueRole}
 * is the league-derived role, null unless the viewer can read the game's league and holds a role in it.
 */
class GameViewerRoleIntegrationTest extends AbstractIntegrationTest {

    private HttpGraphQlTester admin;
    private HttpGraphQlTester orgAdmin;
    private HttpGraphQlTester captain;
    private HttpGraphQlTester rostered;
    private HttpGraphQlTester stranger;
    private Long captainId;
    private Long rosteredId;
    private LeagueTestFixtures fixtures;
    private String pubLeagueId;
    private String hidLeagueId;
    private String pubGameId;
    private String hidGameId;
    private String hidSeasonId;
    private String hidRedsId;
    private String hidBluesId;

    @BeforeEach
    void seedLeagues() {
        admin = provisionedTester("viewer-role-admin");
        orgAdmin = provisionedTester("viewer-role-org-admin");
        captain = provisionedTester("viewer-role-captain");
        rostered = provisionedTester("viewer-role-rostered");
        stranger = provisionedTester("viewer-role-stranger");
        captainId = getCurrentUserId(captain);
        rosteredId = getCurrentUserId(rostered);
        fixtures = new LeagueTestFixtures(admin);

        String orgId = fixtures.createOrganization("Metro");
        fixtures.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));
        pubLeagueId = fixtures.createLeague(orgId, "Open", "PUBLIC");
        hidLeagueId = fixtures.createLeague(orgId, "Hidden", "UNLISTED");

        String pubSeasonId = fixtures.createSeason(pubLeagueId);
        String pubRedsId = fixtures.createTeam(pubSeasonId, "Reds");
        String pubBluesId = fixtures.createTeam(pubSeasonId, "Blues");
        seedRosters(pubLeagueId, pubRedsId, pubBluesId);
        pubGameId = fixtures.scheduleGame(pubLeagueId, pubSeasonId, pubRedsId, pubBluesId, "PUBLIC");

        hidSeasonId = fixtures.createSeason(hidLeagueId);
        hidRedsId = fixtures.createTeam(hidSeasonId, "Reds");
        hidBluesId = fixtures.createTeam(hidSeasonId, "Blues");
        seedRosters(hidLeagueId, hidRedsId, hidBluesId);
        hidGameId = fixtures.scheduleGame(hidLeagueId, hidSeasonId, hidRedsId, hidBluesId, "PUBLIC");
    }

    @Test
    void casualGame_creatorGetsOwner_strangerAndAnonymousGetNull() {
        String casualGameId = createTennisSinglesGameAndGetId(admin);

        viewerRoles(admin, casualGameId)
                .path("game.viewerGameRole")
                .entity(String.class)
                .isEqualTo("OWNER")
                .path("game.viewerLeagueRole")
                .valueIsNull()
                .path("game.league")
                .valueIsNull();
        for (GraphQlTester viewer : List.of(stranger, graphQlTester)) {
            viewerRoles(viewer, casualGameId)
                    .path("game.viewerGameRole")
                    .valueIsNull()
                    .path("game.viewerLeagueRole")
                    .valueIsNull();
        }
    }

    @Test
    void strangerOnPublicGameInUnlistedLeague_getsNullLeagueAndNullLeagueRole() {
        viewerRoles(stranger, hidGameId)
                .path("game.viewerGameRole")
                .valueIsNull()
                .path("game.league")
                .valueIsNull()
                .path("game.viewerLeagueRole")
                .valueIsNull();
    }

    @Test
    void orgAdminWithoutMembership_getsAdmin() {
        assertLeagueRole(orgAdmin, pubGameId, pubLeagueId, "ADMIN");
        assertLeagueRole(orgAdmin, hidGameId, hidLeagueId, "ADMIN");
    }

    @Test
    void leagueCreator_getsAdmin_andOwnerAsGameRole() {
        viewerRoles(admin, hidGameId)
                .path("game.viewerGameRole")
                .entity(String.class)
                .isEqualTo("OWNER")
                .path("game.viewerLeagueRole")
                .entity(String.class)
                .isEqualTo("ADMIN");
    }

    @Test
    void captain_getsCaptain_rosteredMember_getsParticipant() {
        assertLeagueRole(captain, hidGameId, hidLeagueId, "CAPTAIN");
        assertLeagueRole(rostered, hidGameId, hidLeagueId, "PARTICIPANT");
        viewerRoles(captain, hidGameId).path("game.viewerGameRole").valueIsNull();
    }

    /**
     * Regression pin for Precondition 3: {@code game(hid game) { league { id } }} resolves for {@code rostered}
     * (league_member) and {@code orgAdmin} (org_admin). The batch path
     * (readableLeagueIds → isAllowedMany → batch hasPermission with derived roles) is pinned through
     * {@code viewerLeagueRole}; {@code league { id }} does not use it until B2.1 moves {@code Game.league} onto the
     * per-league path.
     */
    @Test
    void batchLeagueRead_unlistedLeague_memberAndNonMemberOrgAdminCanRead() {
        assertLeagueRole(rostered, hidGameId, hidLeagueId, "PARTICIPANT");
        assertLeagueRole(orgAdmin, hidGameId, hidLeagueId, "ADMIN");
    }

    @Test
    void twoGamesInSameUnlistedLeague_oneRequest_bothResolveForMember() {
        String secondHidGameId = fixtures.scheduleGame(hidLeagueId, hidSeasonId, hidBluesId, hidRedsId, "PUBLIC");

        GraphQlTester.Response response =
                captain.document("""
                        query {
                          a: game(id: "%s") { league { id } viewerLeagueRole }
                          b: game(id: "%s") { league { id } viewerLeagueRole }
                        }
                        """.formatted(hidGameId, secondHidGameId)).execute();
        response.errors().verify();
        response.path("a.league.id")
                .entity(String.class)
                .isEqualTo(hidLeagueId)
                .path("b.league.id")
                .entity(String.class)
                .isEqualTo(hidLeagueId)
                .path("a.viewerLeagueRole")
                .entity(String.class)
                .isEqualTo("CAPTAIN")
                .path("b.viewerLeagueRole")
                .entity(String.class)
                .isEqualTo("CAPTAIN");
    }

    @Test
    void departedRosterMemberInUnlistedLeague_getsNull() {
        assertLeagueRole(rostered, hidGameId, hidLeagueId, "PARTICIPANT");

        fixtures.removeMember(hidLeagueId, rosteredId);

        viewerRoles(rostered, hidGameId)
                .path("game.league")
                .valueIsNull()
                .path("game.viewerLeagueRole")
                .valueIsNull();
    }

    @Test
    void removedCaptainInPublicLeague_getsNullNotCaptainOrParticipant() {
        assertLeagueRole(captain, pubGameId, pubLeagueId, "CAPTAIN");

        fixtures.removeMember(pubLeagueId, captainId);

        viewerRoles(captain, pubGameId)
                .path("game.league.id")
                .entity(String.class)
                .isEqualTo(pubLeagueId)
                .path("game.viewerLeagueRole")
                .valueIsNull();
    }

    /** {@code League.viewerIsAdmin} equals the Cerbos {@code league_admin} role, not just an ADMIN membership. */
    @Nested
    class ViewerIsAdmin {

        @Test
        void orgAdminWithoutMembership_isAdmin() {
            leagueViewer(orgAdmin, hidLeagueId)
                    .path("league.viewerIsAdmin")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("league.viewerMembership")
                    .valueIsNull();
        }

        @Test
        void leagueAdmin_isAdmin_member_isNot() {
            leagueViewer(admin, hidLeagueId)
                    .path("league.viewerIsAdmin")
                    .entity(Boolean.class)
                    .isEqualTo(true);
            leagueViewer(rostered, hidLeagueId)
                    .path("league.viewerIsAdmin")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }

        @Test
        void anonymous_isNotAdmin() {
            leagueViewer(graphQlTester, pubLeagueId)
                    .path("league.viewerIsAdmin")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }

        private GraphQlTester.Response leagueViewer(GraphQlTester tester, String leagueId) {
            GraphQlTester.Response response =
                    tester.document("""
                            query { league(idOrSlug: "%s") { viewerIsAdmin viewerMembership { id } } }
                            """.formatted(leagueId)).execute();
            response.errors().verify();
            return response;
        }
    }

    /** Members {@code captain} (captain of Reds) and {@code rostered} (on Blues) into the league. */
    private void seedRosters(String leagueId, String redsId, String bluesId) {
        fixtures.addMember(leagueId, captain, captainId);
        fixtures.addMember(leagueId, rostered, rosteredId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, captainId), captainId);
        fixtures.rosterAndCaptain(bluesId, fixtures.leaguePlayerId(leagueId, rosteredId), null);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private static GraphQlTester.Response viewerRoles(GraphQlTester tester, String gameId) {
        return tester.document("""
                        query { game(id: "%s") { viewerGameRole viewerLeagueRole league { id } } }
                        """.formatted(gameId)).execute();
    }

    private static void assertLeagueRole(GraphQlTester tester, String gameId, String leagueId, String role) {
        viewerRoles(tester, gameId)
                .path("game.league.id")
                .entity(String.class)
                .isEqualTo(leagueId)
                .path("game.viewerLeagueRole")
                .entity(String.class)
                .isEqualTo(role);
    }
}

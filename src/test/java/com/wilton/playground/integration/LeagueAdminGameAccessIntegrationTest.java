package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * The {@code game_league_admin} derived role: league admins (league ADMIN membership or admin of the
 * owning organization) manage a league's games through the legacy core mutations, whoever scheduled
 * them, and see the league's PRIVATE games in every read path.
 */
class LeagueAdminGameAccessIntegrationTest extends AbstractIntegrationTest {

    private HttpGraphQlTester leagueAdmin;
    private HttpGraphQlTester orgAdmin;
    private HttpGraphQlTester coAdmin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private HttpGraphQlTester otherOrgAdmin;
    private LeagueTestFixtures fixtures;
    private String leagueId;
    private String seasonId;
    private String redsId;
    private String bluesId;

    @BeforeEach
    void setUpLeague() {
        leagueAdmin = provisionedTester("lga-league-admin");
        orgAdmin = provisionedTester("lga-org-admin");
        coAdmin = provisionedTester("lga-co-admin");
        member = provisionedTester("lga-member");
        stranger = provisionedTester("lga-stranger");
        otherOrgAdmin = provisionedTester("lga-other-org-admin");
        fixtures = new LeagueTestFixtures(leagueAdmin);

        String orgId = fixtures.createOrganization("Metro");
        leagueId = fixtures.createLeague(orgId, "Open", "PUBLIC");
        seasonId = fixtures.createSeason(leagueId);
        redsId = fixtures.createTeam(seasonId, "Reds");
        bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));
        fixtures.addMember(leagueId, coAdmin, getCurrentUserId(coAdmin));
        fixtures.promoteToAdmin(leagueId, getCurrentUserId(coAdmin));
        fixtures.addMember(leagueId, member, getCurrentUserId(member));

        // An unrelated organization whose admin has no standing in this league.
        new LeagueTestFixtures(otherOrgAdmin).createOrganization("Elsewhere");
    }

    @Test
    void orgAdminOfOwningOrg_startsLeagueGameTheyDidNotCreate() {
        String gameId = scheduleGame("PRIVATE");

        orgAdmin.document("""
                        mutation { startGame(input: { id: %s }) {
                          __typename
                          ... on StartGameResponse { game { gameStatus } }
                        } }
                        """.formatted(gameId))
                .execute()
                .path("startGame.__typename")
                .entity(String.class)
                .isEqualTo("StartGameResponse")
                .path("startGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("IN_PROGRESS");
    }

    @Test
    void orgAdminOfOtherOrg_cannotStartLeagueGame() {
        String gameId = scheduleGame("PUBLIC");

        otherOrgAdmin
                .document("""
                        mutation { startGame(input: { id: %s }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify();
    }

    @Test
    void leagueCoAdmin_updatesTeamScore() {
        String gameId = scheduleGame("PRIVATE");

        updateScore(coAdmin, fixtures.teamInstanceId(gameId, "Reds"))
                .path("updateGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameParticipantResponse");
    }

    @Test
    void leagueMember_cannotUpdateTeamScore() {
        String gameId = scheduleGame("PUBLIC");

        updateScore(member, fixtures.teamInstanceId(gameId, "Reds"))
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify();
    }

    @Test
    void leagueAdmin_seesPrivateLeagueGame_inGamesSearch_andSingleRead() {
        String gameId = scheduleGame("PRIVATE");

        assertThat(searchedGameIds(orgAdmin)).contains(gameId);
        orgAdmin.document("""
                        query { game(id: "%s") { participants(first: 10) { edges { node {
                          ... on TeamInstance { metadata { __typename } }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges")
                .entityList(Object.class)
                .hasSize(2);
    }

    @Test
    void nonAdmin_planUnchanged_privateLeagueGameHidden() {
        String gameId = scheduleGame("PRIVATE");

        assertThat(searchedGameIds(stranger)).doesNotContain(gameId);
        assertThat(searchedGameIds(member)).doesNotContain(gameId);
        stranger.document("""
                        query { game(id: "%s") { id } }
                        """.formatted(gameId))
                .execute()
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify();
    }

    @Test
    void adminOfAnotherLeague_cannotSeeOrManagePrivateGameOfThisLeague() {
        String gameId = scheduleGame("PRIVATE");
        String teamInstanceId = fixtures.teamInstanceId(gameId, "Reds");
        // Non-empty leagueAdminIds that do not contain this game's league, so the role's `in` is evaluated.
        LeagueTestFixtures otherFixtures = new LeagueTestFixtures(otherOrgAdmin);
        otherFixtures.createLeague(otherFixtures.createOrganization("Elsewhere Two"), "Their League", "PUBLIC");

        assertThat(searchedGameIds(otherOrgAdmin)).doesNotContain(gameId);
        // The Cerbos `in` is false, so getGame rejects the single read before any participants resolver runs.
        otherOrgAdmin
                .document("""
                        query { game(id: "%s") { participants(first: 10) { edges { node {
                          ... on TeamInstance { metadata { __typename } }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify();
        updateScore(otherOrgAdmin, teamInstanceId)
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify();
    }

    /** Exercises the JPA visibility plan ({@code leagueId.in(...)}) used by statistic reads by game id. */
    @Test
    void statsOfPrivateLeagueGame_visibleToItsLeagueAdmin_notToAdminOfAnotherLeague() {
        Long memberId = getCurrentUserId(member);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, memberId), null);
        String gameId = scheduleGame("PRIVATE");
        leagueAdmin
                .document("""
                        mutation { startGame(input: { id: %s }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("startGame.__typename")
                .entity(String.class)
                .isEqualTo("StartGameResponse");
        leagueAdmin
                .document("""
                        mutation { saveBasketballStats(input: { userId: %d, gameId: %s, assists: 7 }) {
                          ... on SaveBasketballStatsResponse { basketballStats { id } }
                        } }
                        """.formatted(memberId, gameId))
                .execute()
                .path("saveBasketballStats.basketballStats.id")
                .hasValue();
        // Non-empty leagueAdminIds that exclude this game's league.
        LeagueTestFixtures otherFixtures = new LeagueTestFixtures(otherOrgAdmin);
        otherFixtures.createLeague(otherFixtures.createOrganization("Elsewhere Three"), "Their League", "PUBLIC");

        assertThat(statEdgeCount(orgAdmin, gameId)).isEqualTo(1);
        assertThat(statEdgeCount(otherOrgAdmin, gameId)).isZero();
    }

    private int statEdgeCount(HttpGraphQlTester tester, String gameId) {
        return tester.document("""
                        query { basketballStats(input: { gameIds: [%s] }, first: 10) {
                          edges { node { id } }
                        } }
                        """.formatted(gameId))
                .execute()
                .path("basketballStats.edges")
                .entityList(Object.class)
                .get()
                .size();
    }

    @Test
    void userWithNoLeagues_gamesSearchStillWorks() {
        String gameId = scheduleGame("PUBLIC");

        assertThat(searchedGameIds(stranger)).contains(gameId);
    }

    @Test
    void orgAdminOfManyLeagues_principalAttributeScales() {
        String orgId = fixtures.createOrganization("Sprawl");
        String lastLeagueId = null;
        for (int i = 0; i < 50; i++) {
            lastLeagueId = fixtures.createLeague(orgId, "League " + i, "PUBLIC");
        }
        String bigSeasonId = fixtures.createSeason(lastLeagueId);
        String gameId = fixtures.scheduleGame(
                lastLeagueId,
                bigSeasonId,
                fixtures.createTeam(bigSeasonId, "Reds"),
                fixtures.createTeam(bigSeasonId, "Blues"),
                "PRIVATE");
        fixtures.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));

        assertThat(searchedGameIds(orgAdmin)).contains(gameId);
    }

    @Test
    void leagueAdmin_reportsResultOnPrivateLeagueGameTheyDidNotSchedule() {
        String gameId = scheduleGame("PRIVATE");

        fixtures.reportWithScore(
                orgAdmin,
                gameId,
                fixtures.teamInstanceId(gameId, "Reds"),
                90,
                fixtures.teamInstanceId(gameId, "Blues"),
                80);
    }

    private String scheduleGame(String visibility) {
        return fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, visibility);
    }

    private GraphQlTester.Response updateScore(HttpGraphQlTester tester, String teamInstanceId) {
        return tester.document("""
                        mutation { updateGameParticipant(input: { teamInstance: {
                          id: %s, metadata: { basketball: { score: 42 } }
                        } }) { __typename } }
                        """.formatted(teamInstanceId)).execute();
    }

    private List<String> searchedGameIds(HttpGraphQlTester tester) {
        return tester.document("""
                        query { games(input: { sportType: BASKETBALL }, first: 100) { edges { node { id } } } }
                        """)
                .execute()
                .path("games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}

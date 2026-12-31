package com.wilton.playground.integration;

import static com.wilton.playground.integration.ScoreFixtures.savePoints;
import static com.wilton.playground.integration.StatsTestClient.assertAssistsSaved;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class LeagueAdminGameAccessIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private UserRosterCommands userRosterCommands;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
        fixtures.addOrgAdmin(orgId, orgAdmin, getCurrentUserId(orgAdmin));
        fixtures.addMember(leagueId, coAdmin, getCurrentUserId(coAdmin));
        fixtures.changeRole(leagueId, getCurrentUserId(coAdmin), "ADMIN");
        fixtures.addMember(leagueId, member, getCurrentUserId(member));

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
                .path("startGame.__typename")
                .entity(String.class)
                .isEqualTo("RefusedError");
    }

    @Test
    void leagueCoAdmin_updatesTeamScore() {
        String gameId = scheduleGame("PRIVATE");
        MemberTestFixtures.does(coAdmin, "startGame(input: { id: %s })".formatted(gameId));

        assertThat(saveScore(coAdmin, gameId)).isEqualTo("SaveGameScoreResponse");
    }

    @Test
    void leagueMember_cannotUpdateTeamScore() {
        String gameId = scheduleGame("PUBLIC");

        assertThat(saveScore(member, gameId)).isEqualTo("RefusedError");
    }

    @Test
    void leagueAdmin_seesPrivateLeagueGame_amongAPersonsGames_andSingleRead() {
        String gameId = privateGameWithTheMember();

        assertThat(gamesOfTheMember(orgAdmin)).containsExactly(gameId);
        orgAdmin.document("""
                        query { game(id: "%s") { sides { score { __typename } } } }
                        """.formatted(gameId))
                .execute()
                .path("game.sides")
                .entityList(Object.class)
                .hasSize(2);
    }

    @Test
    void somebodyOutsideTheLeague_doesNotSeeItsPrivateGame() {
        String gameId = privateGameWithTheMember();

        assertThat(gamesOfTheMember(stranger)).isEmpty();
        assertThat(gamesOfTheMember(member)).containsExactly(gameId);
        stranger.document("""
                        query { game(id: "%s") { id } }
                        """.formatted(gameId))
                .execute()
                .errors()
                .expect(error -> "NOT_FOUND".equals(error.getExtensions().get("classification")))
                .verify();
    }

    @Test
    void adminOfAnotherLeague_cannotSeeOrManagePrivateGameOfThisLeague() {
        String gameId = privateGameWithTheMember();
        LeagueTestFixtures otherFixtures = new LeagueTestFixtures(otherOrgAdmin);
        otherFixtures.createLeague(otherFixtures.createOrganization("Elsewhere Two"), "Their League", "PUBLIC");

        assertThat(gamesOfTheMember(otherOrgAdmin)).isEmpty();
        otherOrgAdmin
                .document("""
                        query { game(id: "%s") { sides { score { __typename } } } }
                        """.formatted(gameId))
                .execute()
                .errors()
                .expect(error -> "NOT_FOUND".equals(error.getExtensions().get("classification")))
                .verify();
        assertThat(saveScore(otherOrgAdmin, gameId)).isEqualTo("RefusedError");
    }

    @Test
    void statsOfPrivateLeagueGame_visibleToItsLeagueAdmin_notToAdminOfAnotherLeague() {
        Long memberId = getCurrentUserId(member);
        fixtures.rosterAndCaptain(redsId, fixtures.memberId(leagueId, memberId), null);
        String gameId = scheduleGame("PRIVATE");
        leagueAdmin
                .document("""
                        mutation { startGame(input: { id: %s }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("startGame.__typename")
                .entity(String.class)
                .isEqualTo("StartGameResponse");
        assertAssistsSaved(saveAssists(leagueAdmin, rosters.placeOf(gameId, memberId), gameId, 7), 7);
        LeagueTestFixtures otherFixtures = new LeagueTestFixtures(otherOrgAdmin);
        otherFixtures.createLeague(otherFixtures.createOrganization("Elsewhere Three"), "Their League", "PUBLIC");

        assertThat(statEdgeCount(orgAdmin, gameId)).isEqualTo(1);
        assertThat(statEdgeCount(otherOrgAdmin, gameId)).isZero();
    }

    @Test
    void addingAnAthlete_leagueAdminAllowed_adminOfAnotherLeagueDenied() {
        String gameId = createPrivateTennisGame(stranger);
        new CommunityRows(jdbcTemplate).putInLeague(Long.valueOf(gameId), Long.valueOf(leagueId));
        LeagueTestFixtures otherFixtures = new LeagueTestFixtures(otherOrgAdmin);
        otherFixtures.createLeague(otherFixtures.createOrganization("Elsewhere Four"), "Their League", "PUBLIC");
        Long memberId = getCurrentUserId(member);

        assertThatThrownBy(() -> addToGame(gameId, memberId, principalOf(otherOrgAdmin)))
                .isInstanceOf(AccessDeniedException.class);
        Long sideId = addToGame(gameId, memberId, principalOf(orgAdmin)).getId();
        assertThat(rosters.membersOfTeam(sideId)).containsExactly(memberId);
    }

    private GameSide addToGame(String gameId, Long userId, PlaygroundPrincipal principal) {
        return userRosterCommands.addAthlete(
                new AddAthleteRequest(UUID.randomUUID(), Long.valueOf(gameId), null, userId, null, null, null, null),
                principal);
    }

    private String createPrivateTennisGame(HttpGraphQlTester creator) {
        return creator.document("""
                        mutation { createGame(input: {
                          requestId: "%s", localStart: "%s", timeZone: "UTC", sport: { tennis: { format: SINGLES } }, visibility: PRIVATE
                        }) { ... on CreateGameResponse { game { id } } } }
                        """.formatted(
                        UUID.randomUUID(), LocalDateTime.now(ZoneOffset.UTC).plusDays(3)))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private PlaygroundPrincipal principalOf(HttpGraphQlTester tester) {
        Long id = getCurrentUserId(tester);
        return new PlaygroundPrincipal(
                id,
                "lga-" + id,
                "lga-" + id + "@example.com",
                "Lga",
                "User",
                "Lga User " + id,
                Set.of(new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + "USER")),
                Locale.US,
                new ConcurrentHashMap<>());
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

        assertThat(gameIds(stranger, "sportType: BASKETBALL")).contains(gameId);
    }

    @Test
    void orgAdminOfManyLeagues_principalAttributeScales() {
        String orgId = fixtures.createOrganization("Sprawl");
        String lastLeagueId = null;
        for (int i = 0; i < 50; i++) {
            lastLeagueId = fixtures.createLeague(orgId, "League " + i, "PUBLIC");
        }
        String bigSeasonId = fixtures.createSeason(lastLeagueId);
        String bigRedsId = fixtures.createTeam(bigSeasonId, "Reds");
        fixtures.addMember(lastLeagueId, member, getCurrentUserId(member));
        fixtures.addPlayerToTeam(bigRedsId, fixtures.memberId(lastLeagueId, getCurrentUserId(member)));
        String gameId =
                fixtures.scheduleGame(bigSeasonId, bigRedsId, fixtures.createTeam(bigSeasonId, "Blues"), "PRIVATE");
        fixtures.addOrgAdmin(orgId, orgAdmin, getCurrentUserId(orgAdmin));

        assertThat(gamesOfTheMember(orgAdmin)).containsExactly(gameId);
    }

    @Test
    void leagueAdmin_reportsResultOnPrivateLeagueGameTheyDidNotSchedule() {
        String gameId = fixtures.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PRIVATE");

        fixtures.reportWithScore(
                orgAdmin, gameId, fixtures.sideId(gameId, "Reds"), 90, fixtures.sideId(gameId, "Blues"), 80);
    }

    private String scheduleGame(String visibility) {
        return fixtures.scheduleGame(seasonId, redsId, bluesId, visibility);
    }

    private String saveScore(HttpGraphQlTester tester, String gameId) {
        return savePoints(tester, gameId, fixtures.sideId(gameId, "Reds"), 42, fixtures.sideId(gameId, "Blues"), 40);
    }

    private String privateGameWithTheMember() {
        fixtures.addPlayerToTeam(redsId, fixtures.memberId(leagueId, getCurrentUserId(member)));
        return scheduleGame("PRIVATE");
    }

    private List<String> gamesOfTheMember(HttpGraphQlTester tester) {
        return gameIds(tester, "userId: " + getCurrentUserId(member));
    }

    private static List<String> gameIds(HttpGraphQlTester tester, String filter) {
        return tester.document("""
                        query { games(input: { %s }, first: 100) { edges { node { id } } } }
                        """.formatted(filter))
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

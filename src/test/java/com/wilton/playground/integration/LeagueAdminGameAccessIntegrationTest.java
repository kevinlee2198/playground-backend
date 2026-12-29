package com.wilton.playground.integration;

import static com.wilton.playground.integration.ScoreFixtures.savePoints;
import static com.wilton.playground.integration.StatsTestClient.assertAssistsSaved;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameWriteGate;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class LeagueAdminGameAccessIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private GameParticipantService gameParticipantService;

    @Autowired
    private GameWriteGate gameWriteGate;

    @Autowired
    private PlatformTransactionManager transactionManager;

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
        fixtures.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));
        fixtures.addMember(leagueId, coAdmin, getCurrentUserId(coAdmin));
        fixtures.promoteToAdmin(leagueId, getCurrentUserId(coAdmin));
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

        assertThat(saveScore(coAdmin, gameId)).isEqualTo("SaveGameScoreResponse");
    }

    @Test
    void leagueMember_cannotUpdateTeamScore() {
        String gameId = scheduleGame("PUBLIC");

        assertThat(saveScore(member, gameId)).isEqualTo("RefusedError");
    }

    @Test
    void leagueAdmin_seesPrivateLeagueGame_inGamesSearch_andSingleRead() {
        String gameId = scheduleGame("PRIVATE");

        assertThat(searchedGameIds(orgAdmin)).contains(gameId);
        orgAdmin.document("""
                        query { game(id: "%s") { participants(first: 10) { edges { node {
                          ... on TeamInstance { score { __typename } }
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
        LeagueTestFixtures otherFixtures = new LeagueTestFixtures(otherOrgAdmin);
        otherFixtures.createLeague(otherFixtures.createOrganization("Elsewhere Two"), "Their League", "PUBLIC");

        assertThat(searchedGameIds(otherOrgAdmin)).doesNotContain(gameId);
        otherOrgAdmin
                .document("""
                        query { game(id: "%s") { participants(first: 10) { edges { node {
                          ... on TeamInstance { score { __typename } }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify();
        assertThat(saveScore(otherOrgAdmin, gameId)).isEqualTo("RefusedError");
    }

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
        assertAssistsSaved(saveAssists(leagueAdmin, memberId, gameId, 7), 7);
        LeagueTestFixtures otherFixtures = new LeagueTestFixtures(otherOrgAdmin);
        otherFixtures.createLeague(otherFixtures.createOrganization("Elsewhere Three"), "Their League", "PUBLIC");

        assertThat(statEdgeCount(orgAdmin, gameId)).isEqualTo(1);
        assertThat(statEdgeCount(otherOrgAdmin, gameId)).isZero();
    }

    @Test
    void individualParticipantCreate_leagueAdminAllowed_adminOfAnotherLeagueDenied() {
        String gameId = createPrivateTennisGame(stranger);
        jdbcTemplate.update("update game set league_id = ? where id = ?", Long.valueOf(leagueId), Long.valueOf(gameId));
        LeagueTestFixtures otherFixtures = new LeagueTestFixtures(otherOrgAdmin);
        otherFixtures.createLeague(otherFixtures.createOrganization("Elsewhere Four"), "Their League", "PUBLIC");
        Long memberId = getCurrentUserId(member);

        assertThatThrownBy(() -> addToGame(gameId, memberId, principalOf(otherOrgAdmin)))
                .isInstanceOf(AccessDeniedException.class);
        Long sideId = addToGame(gameId, memberId, principalOf(orgAdmin)).getId();
        assertThat(jdbcTemplate.queryForList(
                        "select p.user_id from game_player gp join person p on p.id = gp.person_id where gp.side_id = ?",
                        Long.class,
                        sideId))
                .containsExactly(memberId);
    }

    private GameSide addToGame(String gameId, Long userId, PlaygroundPrincipal principal) {
        return new TransactionTemplate(transactionManager)
                .execute(_ -> gameParticipantService.createIndividualParticipant(
                        gameWriteGate.lockForWrite(Long.valueOf(gameId)).orElseThrow(), userId, principal));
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

    private String saveScore(HttpGraphQlTester tester, String gameId) {
        return savePoints(
                tester,
                gameId,
                fixtures.teamInstanceId(gameId, "Reds"),
                42,
                fixtures.teamInstanceId(gameId, "Blues"),
                40);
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

package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.GROUP_SHARE_LOCK;
import static com.wilton.playground.integration.ArchiveRaceSupport.LEAGUE_SHARE_LOCK;
import static com.wilton.playground.integration.ArchiveRaceSupport.LEAGUE_UPDATE;
import static com.wilton.playground.integration.ArchiveRaceSupport.assertGameRowFree;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.ArchiveRaceSupport.typename;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehindThenProbe;
import static com.wilton.playground.integration.ArchiveRaceSupport.withoutWaiting;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.competition.service.GameResultService;
import com.wilton.playground.league.competition.service.LeaguePlayerService;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.SeasonService;
import com.wilton.playground.league.competition.service.dto.ReportWithScoreInput;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Pins through the real services that a competition write and an archive of the same League serialize on the
 * league row, in both orders, and never deadlock. A game-targeted write takes the league's share lock before the
 * game lock: behind an archive it blocks on the league's {@code for share} while holding no game lock (the probe
 * takes the game row from a third transaction), and an archive behind it blocks on its own {@code update} of the
 * league row. Games start a day in the past. A group placeholder-player write behind a group archive blocks on the
 * group's {@code for share} the same way.
 */
class ArchiveCompetitionRaceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private GameResultService gameResultService;

    @Autowired
    private LeagueScheduleService leagueScheduleService;

    @Autowired
    private SeasonService seasonService;

    @Autowired
    private LeagueTeamService leagueTeamService;

    @Autowired
    private LeaguePlayerService leaguePlayerService;

    @Autowired
    private LeagueService leagueService;

    @Autowired
    private GroupService groupService;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Caller admin;
    private Caller homeCaptain;
    private LeagueTestFixtures leagues;

    @BeforeEach
    void setUp() {
        admin = provisioned("acr-admin");
        homeCaptain = provisioned("acr-home-captain");
        leagues = new LeagueTestFixtures(admin.tester());
    }

    // ============================================================================
    // Archive in flight: the write waits on the league's share lock, holding no game lock, then refuses
    // ============================================================================

    @Test
    void archiveInFlight_reportWithScore_waitsOnTheLeagueWithoutHoldingTheGame() throws Exception {
        Competition competition = competition();

        String answer = waiterBehindThenProbe(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(admin, reportWithScore(competition)),
                () -> assertGameRowFree(transactionManager, gameRepository, jdbcTemplate, competition.gameId()));

        assertThat(answer).isEqualTo("LeagueArchivedError");
        assertThat(resultRows(competition.gameId())).isZero();
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void archiveInFlight_confirm_waitsOnTheLeagueWithoutHoldingTheGame() throws Exception {
        Competition competition = competition();
        assertThat(typename(homeCaptain, reportWithScore(competition))).isEqualTo("ReportGameResultResponse");

        String answer = waiterBehindThenProbe(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(admin, "confirmGameResult(input: { gameId: \"%d\" })".formatted(competition.gameId())),
                () -> assertGameRowFree(transactionManager, gameRepository, jdbcTemplate, competition.gameId()));

        assertThat(answer).isEqualTo("LeagueArchivedError");
        assertThat(jdbcTemplate.queryForObject(
                        "select confirmed_at is null from game_result where id = ?",
                        Boolean.class,
                        competition.gameId()))
                .isTrue();
        assertThat(gameStatus(competition.gameId())).isNotEqualTo("FINALIZED");
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void archiveInFlight_forfeit_waitsOnTheLeagueWithoutHoldingTheGame() throws Exception {
        Competition competition = competition();

        String answer = waiterBehindThenProbe(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(
                        admin,
                        "forfeitGame(input: { gameId: \"%d\", winnerTeamInstanceId: \"%d\" })"
                                .formatted(competition.gameId(), competition.homeTeamInstanceId())),
                () -> assertGameRowFree(transactionManager, gameRepository, jdbcTemplate, competition.gameId()));

        assertThat(answer).isEqualTo("LeagueArchivedError");
        assertThat(gameStatus(competition.gameId())).isEqualTo("SCHEDULED");
        assertThat(resultRows(competition.gameId())).isZero();
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    /** createScheduledGame runs in its own REQUIRES_NEW transaction, so it can only be a waiter here, never a holder. */
    @Test
    void archiveInFlight_createScheduledGame_waitsThenGetsLeagueArchived_noGameRow() throws Exception {
        Competition competition = competition();
        int gamesBefore = gameRows(competition.leagueId());

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(admin, """
                        createScheduledGame(input: {
                          leagueId: "%d", seasonId: "%d", homeTeamId: "%d", awayTeamId: "%d",
                          startDate: "%s", visibility: PUBLIC
                        })""".formatted(
                                competition.leagueId(),
                                competition.seasonId(),
                                competition.homeTeamId(),
                                competition.awayTeamId(),
                                aDayAgo())));

        assertThat(answer).isEqualTo("LeagueArchivedError");
        assertThat(gameRows(competition.leagueId())).isEqualTo(gamesBefore);
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void archiveInFlight_createSeason_waitsThenGetsLeagueArchived_noSeasonRow() throws Exception {
        Competition competition = competition();
        int seasonsBefore = seasonRows(competition.leagueId());

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(
                        admin,
                        "createSeason(input: { leagueId: \"%d\", name: \"Autumn\" })"
                                .formatted(competition.leagueId())));

        assertThat(answer).isEqualTo("LeagueArchivedError");
        assertThat(seasonRows(competition.leagueId())).isEqualTo(seasonsBefore);
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void archiveInFlight_createLeagueTeam_waitsThenGetsLeagueArchived_noTeamRow() throws Exception {
        Competition competition = competition();
        int teamsBefore = teamRows(competition.seasonId());

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(
                        admin,
                        "createLeagueTeam(input: { seasonId: \"%d\", name: \"Third\" })"
                                .formatted(competition.seasonId())));

        assertThat(answer).isEqualTo("LeagueArchivedError");
        assertThat(teamRows(competition.seasonId())).isEqualTo(teamsBefore);
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void archiveInFlight_addLeaguePlayerToTeam_waitsThenGetsLeagueArchived_rosterUnchanged() throws Exception {
        Competition competition = competition();
        String playerId = leagues.createPlaceholderPlayer(competition.leagueId().toString(), "Ghost");
        int rosterBefore = activeRosterRows(competition.awayTeamId());

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(
                        admin,
                        "addLeaguePlayerToTeam(input: { teamId: \"%d\", playerId: \"%s\" })"
                                .formatted(competition.awayTeamId(), playerId)));

        assertThat(answer).isEqualTo("LeagueArchivedError");
        assertThat(activeRosterRows(competition.awayTeamId())).isEqualTo(rosterBefore);
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    // ============================================================================
    // Group archive in flight: the group player write waits on the group's share lock, then refuses
    // ============================================================================

    @Test
    void archiveGroupInFlight_createGroupPlaceholderPlayer_waitsThenGetsGroupArchived_noRow() throws Exception {
        Long groupId = Long.parseLong(new GroupTestFixtures(admin.tester()).createGroup("Race Group"));

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveGroup " + groupId,
                () -> groupService.archiveGroup(groupId, principal(admin)),
                GROUP_SHARE_LOCK,
                () -> typename(
                        admin,
                        "createGroupPlaceholderPlayer(input: { groupId: \"%d\", displayName: \"Ringer\" })"
                                .formatted(groupId)));

        assertThat(answer).isEqualTo("GroupArchivedError");
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from group_player where group_id = ?", Integer.class, groupId))
                .isZero();
        assertThat(jdbcTemplate.queryForObject("select status from casual_group where id = ?", String.class, groupId))
                .isEqualTo("ARCHIVED");
    }

    // ============================================================================
    // Write in flight: the archive waits on its league-row update; the write lands first
    // ============================================================================

    @Test
    void reportInFlight_archiveWaits_resultLands_thenArchived() throws Exception {
        Competition competition = competition();

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "reportWithScore " + competition.gameId(),
                () -> gameResultService.reportWithScore(
                        competition.gameId(), scores(competition), principal(homeCaptain)),
                LEAGUE_UPDATE,
                () -> typename(admin, "archiveLeague(leagueId: \"%d\")".formatted(competition.leagueId())));

        assertThat(answer).isEqualTo("ArchiveLeagueResponse");
        assertThat(jdbcTemplate.queryForObject(
                        "select reported_at is not null from game_result where id = ?",
                        Boolean.class,
                        competition.gameId()))
                .isTrue();
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void rescheduleInFlight_archiveWaits_newStartLands_thenArchived() throws Exception {
        Competition competition = competition();
        Instant twoDaysAgo = aDayAgo().minus(1, ChronoUnit.DAYS);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "rescheduleGame " + competition.gameId(),
                () -> leagueScheduleService.rescheduleGame(competition.gameId(), twoDaysAgo, principal(admin)),
                LEAGUE_UPDATE,
                () -> typename(admin, "archiveLeague(leagueId: \"%d\")".formatted(competition.leagueId())));

        assertThat(answer).isEqualTo("ArchiveLeagueResponse");
        assertThat(jdbcTemplate.queryForObject(
                        "select start_date from game where id = ?", Timestamp.class, competition.gameId()))
                .isEqualTo(Timestamp.from(twoDaysAgo));
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    // ============================================================================
    // Writes share the league lock: one game's write never waits for another's
    // ============================================================================

    @Test
    void reportInFlight_reportOnAnotherGameDoesNotWait() throws Exception {
        Competition competition = competition();
        Competition secondGame = anotherGame(competition);

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "reportWithScore " + competition.gameId(),
                        () -> gameResultService.reportWithScore(
                                competition.gameId(), scores(competition), principal(homeCaptain)))) {
            gate.hold();

            String secondReport = withoutWaiting(
                    pool.submit(() -> typename(homeCaptain, reportWithScore(secondGame))),
                    "the report on game " + secondGame.gameId());

            assertThat(secondReport).isEqualTo("ReportGameResultResponse");
            gate.release();
        }

        assertThat(resultRows(competition.gameId())).isOne();
        assertThat(resultRows(secondGame.gameId())).isOne();
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    /** The ids of one competition: a league, its season, teams Home and Away, and one game between them. */
    private record Competition(
            Long leagueId,
            Long seasonId,
            Long homeTeamId,
            Long awayTeamId,
            Long gameId,
            Long homeTeamInstanceId,
            Long awayTeamInstanceId) {}

    /**
     * An UNLISTED league with one season and teams Home (captained and rostered by {@code homeCaptain}) and Away,
     * and one PUBLIC game between them, SCHEDULED and started a day ago.
     */
    private Competition competition() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Race Org"), "Race League", "UNLISTED");
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        String awayTeamId = leagues.createTeam(seasonId, "Away");
        leagues.addMember(leagueId, homeCaptain.tester(), homeCaptain.id());
        leagues.rosterAndCaptain(homeTeamId, leagues.leaguePlayerId(leagueId, homeCaptain.id()), homeCaptain.id());
        String gameId = leagues.scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, "PUBLIC", aDayAgo());
        return new Competition(
                Long.parseLong(leagueId),
                Long.parseLong(seasonId),
                Long.parseLong(homeTeamId),
                Long.parseLong(awayTeamId),
                Long.parseLong(gameId),
                Long.parseLong(leagues.teamInstanceId(gameId, "Home")),
                Long.parseLong(leagues.teamInstanceId(gameId, "Away")));
    }

    /** A second game between the same teams, in the same league and season, also started a day ago. */
    private Competition anotherGame(Competition competition) {
        String gameId = leagues.scheduleGame(
                competition.leagueId().toString(),
                competition.seasonId().toString(),
                competition.homeTeamId().toString(),
                competition.awayTeamId().toString(),
                "PUBLIC",
                aDayAgo());
        return new Competition(
                competition.leagueId(),
                competition.seasonId(),
                competition.homeTeamId(),
                competition.awayTeamId(),
                Long.parseLong(gameId),
                Long.parseLong(leagues.teamInstanceId(gameId, "Home")),
                Long.parseLong(leagues.teamInstanceId(gameId, "Away")));
    }

    private static Instant aDayAgo() {
        return Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    }

    /** Home 90, Away 80. */
    private static ReportWithScoreInput scores(Competition competition) {
        return new ReportWithScoreInput.Basketball(List.of(
                new ReportWithScoreInput.TeamScore(competition.homeTeamInstanceId(), 90),
                new ReportWithScoreInput.TeamScore(competition.awayTeamInstanceId(), 80)));
    }

    /** The GraphQL call reporting Home 90, Away 80 on the competition's game. */
    private static String reportWithScore(Competition competition) {
        return """
                reportGameResultWithScore(input: {
                  gameId: "%d",
                  scores: { basketball: { teamScores: [
                    { teamInstanceId: "%d", value: 90 },
                    { teamInstanceId: "%d", value: 80 }
                  ] } }
                })""".formatted(competition.gameId(), competition.homeTeamInstanceId(), competition.awayTeamInstanceId());
    }

    private int resultRows(Long gameId) {
        return jdbcTemplate.queryForObject("select count(*) from game_result where id = ?", Integer.class, gameId);
    }

    private int gameRows(Long leagueId) {
        return jdbcTemplate.queryForObject("select count(*) from game where league_id = ?", Integer.class, leagueId);
    }

    private int seasonRows(Long leagueId) {
        return jdbcTemplate.queryForObject("select count(*) from season where league_id = ?", Integer.class, leagueId);
    }

    private int teamRows(Long seasonId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from league_team where season_id = ?", Integer.class, seasonId);
    }

    private int activeRosterRows(Long teamId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from league_team_roster where team_id = ? and removed_at is null",
                Integer.class,
                teamId);
    }

    private String gameStatus(Long gameId) {
        return jdbcTemplate.queryForObject("select game_status from game where id = ?", String.class, gameId);
    }

    private String leagueStatus(Long leagueId) {
        return jdbcTemplate.queryForObject("select status from league where id = ?", String.class, leagueId);
    }

    private Caller provisioned(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        provisionUser(tester);
        return new Caller(tester, getCurrentUserId(tester), sub);
    }
}

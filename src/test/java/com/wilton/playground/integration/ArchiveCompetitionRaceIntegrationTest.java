package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.GAMES_IN_ID_ORDER_LOCK;
import static com.wilton.playground.integration.ArchiveRaceSupport.GAME_INSERT;
import static com.wilton.playground.integration.ArchiveRaceSupport.GROUP_ROW_LOCK;
import static com.wilton.playground.integration.ArchiveRaceSupport.GROUP_SHARE_LOCK;
import static com.wilton.playground.integration.ArchiveRaceSupport.GROUP_UPDATE;
import static com.wilton.playground.integration.ArchiveRaceSupport.LEAGUE_SHARE_LOCK;
import static com.wilton.playground.integration.ArchiveRaceSupport.LEAGUE_UPDATE;
import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static com.wilton.playground.integration.ArchiveRaceSupport.assertGameRowFree;
import static com.wilton.playground.integration.ArchiveRaceSupport.assertSeriesRowFree;
import static com.wilton.playground.integration.ArchiveRaceSupport.assertTeamInstanceRowFree;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.ArchiveRaceSupport.typename;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehindThenProbe;
import static com.wilton.playground.integration.ArchiveRaceSupport.withoutWaiting;
import static com.wilton.playground.integration.LeagueTestFixtures.newYorkClockTime;
import static com.wilton.playground.integration.ScoreFixtures.savePoints;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import com.wilton.playground.league.casual.service.GameFromSeriesService;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupMembershipService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.OccurrenceRsvpService;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import com.wilton.playground.league.competition.service.GameResultService;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.SeasonService;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class ArchiveCompetitionRaceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private GameResultService gameResultService;

    @Autowired
    private GameService gameService;

    @Autowired
    private SeasonService seasonService;

    @Autowired
    private LeagueService leagueService;

    @Autowired
    private GroupService groupService;

    @Autowired
    private GameFromSeriesService gameFromSeriesService;

    @Autowired
    private GameSeriesService gameSeriesService;

    @Autowired
    private OccurrenceRsvpService occurrenceRsvpService;

    @Autowired
    private GroupMembershipService groupMembershipService;

    @Autowired
    private GameLifecycleService gameLifecycleService;

    @Autowired
    private GameParticipantService gameParticipantService;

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

    @Test
    void archiveInFlight_report_waitsOnTheLeagueWithoutHoldingTheGame() throws Exception {
        Competition competition = competition();

        String answer = waiterBehindThenProbe(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(admin, report(competition)),
                () -> assertGameRowFree(transactionManager, gameRepository, jdbcTemplate, competition.gameId()));

        assertThat(answer).isEqualTo("RefusedError");
        assertThat(resultRows(competition.gameId())).isZero();
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void archiveInFlight_confirm_waitsOnTheLeagueWithoutHoldingTheGame() throws Exception {
        Competition competition = competition();
        assertThat(typename(homeCaptain, report(competition))).isEqualTo("ReportGameResultResponse");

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
                          localStart: "%s", visibility: PUBLIC
                        })""".formatted(
                                competition.leagueId(),
                                competition.seasonId(),
                                competition.homeTeamId(),
                                competition.awayTeamId(),
                                newYorkClockTime(aDayAgo()))));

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
                        "createSeason(input: { requestId: \"%s\", leagueId: \"%d\", name: \"Autumn\" })"
                                .formatted(UUID.randomUUID(), competition.leagueId())));

        assertThat(answer).isEqualTo("RefusedError");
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

    @Test
    void archiveInFlight_startGame_waitsOnTheLeagueWithoutHoldingTheGame() throws Exception {
        Competition competition = competition();

        String answer = waiterBehindThenProbe(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(admin, startGame(competition.gameId())),
                () -> assertGameRowFree(transactionManager, gameRepository, jdbcTemplate, competition.gameId()));

        assertThat(answer).isEqualTo("RefusedError");
        assertThat(gameStatus(competition.gameId())).isEqualTo("SCHEDULED");
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void archiveInFlight_unfinalize_waitsOnTheLeagueWithoutHoldingTheGame_confirmationKept() throws Exception {
        Competition competition = competition();
        confirmed(competition);

        String answer = waiterBehindThenProbe(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(admin, "unfinalizeGameResults(input: { id: \"%d\" })".formatted(competition.gameId())),
                () -> assertGameRowFree(transactionManager, gameRepository, jdbcTemplate, competition.gameId()));

        assertThat(answer).isEqualTo("RefusedError");
        assertThat(gameStatus(competition.gameId())).isEqualTo("FINALIZED");
        assertThat(confirmedAtSet(competition.gameId())).isTrue();
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void archiveInFlight_saveGameScore_waitsOnTheLeagueWithoutHoldingTheGame() throws Exception {
        Competition competition = competition();

        String answer = waiterBehindThenProbe(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> savePoints(
                        admin.tester(),
                        competition.gameId().toString(),
                        competition.homeTeamInstanceId().toString(),
                        2,
                        competition.awayTeamInstanceId().toString(),
                        1),
                () -> assertGameRowFree(transactionManager, gameRepository, jdbcTemplate, competition.gameId()));

        assertThat(answer).isEqualTo("RefusedError");
        assertThat(jdbcTemplate.queryForObject("select count(*) from points_score", Integer.class))
                .isZero();
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void archiveInFlight_addToTeam_waitsOnTheLeagueWithoutHoldingTheTeamInstance() throws Exception {
        Competition competition = competition();
        Caller added = provisioned("acr-added");
        List<Long> rosterBefore = roster(competition.homeTeamInstanceId());

        String answer = waiterBehindThenProbe(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(
                        admin,
                        "addUserToTeamInstance(input: { teamInstanceId: \"%d\", userId: \"%d\" })"
                                .formatted(competition.homeTeamInstanceId(), added.id())),
                () -> assertTeamInstanceRowFree(transactionManager, jdbcTemplate, competition.homeTeamInstanceId()));

        assertThat(answer).isEqualTo("RefusedError");
        assertThat(roster(competition.homeTeamInstanceId())).isEqualTo(rosterBefore);
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void archiveInFlight_saveStats_waitsOnTheLeague_thenIsRefused_noStatsRow() throws Exception {
        Competition competition = competition();
        assertThat(typename(admin, startGame(competition.gameId()))).isEqualTo("StartGameResponse");

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(
                        admin,
                        StatsTestClient.call(
                                StatsMutation.BASKETBALL,
                                competition.gameId(),
                                StatsTestClient.row(homeCaptain.id(), "assists: 5"))));

        assertThat(answer).isEqualTo(StatsTestClient.REFUSED);
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from basketball_stats where game_id = ?", Integer.class, competition.gameId()))
                .isZero();
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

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

    @Test
    void materializeInFlight_archiveGroupWaitsOnTheGroup_thenCancelsTheNewGame() throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "createGameFromSeriesOccurrence " + series.seriesId(),
                () -> gameFromSeriesService.createGameFromSeriesOccurrence(
                        series.seriesId(), series.firstOccurrence(), principal(member)),
                GROUP_UPDATE,
                () -> archiveGroup(series.groupId()));

        assertThat(answer).isEqualTo("ArchiveGroupResponse");
        assertThat(occurrenceGameStatuses(series)).containsExactly("CANCELLED");
    }

    @Test
    void archiveGroupInFlight_materialize_waitsOnTheGroupWithoutHoldingTheSeries_thenGetsGroupArchived()
            throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveGroup " + series.groupId(),
                () -> groupService.archiveGroup(series.groupId(), principal(admin)),
                GROUP_SHARE_LOCK,
                () -> typename(member, materialize(series)));

        assertThat(answer).isEqualTo("GroupArchivedError");
        assertThat(occurrenceGameStatuses(series)).isEmpty();
        assertThat(seriesStatus(series.seriesId())).isEqualTo("ENDED");
    }

    @Test
    void createGameSeriesInFlight_archiveGroupWaitsOnTheGroup_thenEndsTheNewSeries() throws Exception {
        Long groupId = Long.parseLong(new GroupTestFixtures(admin.tester()).createGroup("Race Group"));

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "createGameSeries " + groupId,
                () -> gameSeriesService.createGameSeries(seriesRequest(groupId), principal(admin)),
                GROUP_UPDATE,
                () -> archiveGroup(groupId));

        assertThat(answer).isEqualTo("ArchiveGroupResponse");
        assertThat(jdbcTemplate.queryForList(
                        "select status from game_series where group_id = ?", String.class, groupId))
                .containsExactly("ENDED");
    }

    @Test
    void archiveGroupInFlight_createGameSeries_waitsThenGetsGroupArchived_noSeriesRow() throws Exception {
        Long groupId = Long.parseLong(new GroupTestFixtures(admin.tester()).createGroup("Race Group"));

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveGroup " + groupId,
                () -> groupService.archiveGroup(groupId, principal(admin)),
                GROUP_SHARE_LOCK,
                () -> typename(admin, """
                        createGameSeries(input: {
                          groupId: %d, name: "Weekly Run", recurrence: {}, dtstart: "2030-01-08T19:00",
                          durationMinutes: 90,
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        })""".formatted(groupId)));

        assertThat(answer).isEqualTo("GroupArchivedError");
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from game_series where group_id = ?", Integer.class, groupId))
                .isZero();
    }

    @Test
    void withdrawInFlight_archiveGroupWaitsOnTheGroup_thenArchives() throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);
        Long gameId = materialized(member, series);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "withdrawFromOccurrence " + series.seriesId(),
                () -> occurrenceRsvpService.withdrawFromOccurrence(
                        series.seriesId(), series.firstOccurrence(), principal(member)),
                GROUP_UPDATE,
                () -> archiveGroup(series.groupId()));

        assertThat(answer).isEqualTo("ArchiveGroupResponse");
        assertThat(participantRows(gameId, member.id())).isZero();
        assertThat(gameStatus(gameId)).isEqualTo("CANCELLED");
    }

    @Test
    void archiveGroupInFlight_withdraw_waitsOnTheGroupWithoutHoldingTheSeries() throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);
        Long gameId = materialized(member, series);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveGroup " + series.groupId(),
                () -> groupService.archiveGroup(series.groupId(), principal(admin)),
                GROUP_SHARE_LOCK,
                () -> typename(member, withdraw(series)));

        assertThat(answer).isEqualTo("GroupArchivedError");
        assertThat(participantRows(gameId, member.id())).isOne();
        assertThat(rsvpStatus(series, member.id())).isEqualTo("YES");
    }

    @Test
    void leaveGroupInFlight_withAFrozenYes_archiveGroupWaitsOnTheGroup_thenCancelsTheGame() throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);
        Long gameId = materialized(member, series);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "leaveGroup " + series.groupId(),
                () -> groupMembershipService.leaveGroup(series.groupId(), principal(member)),
                GROUP_UPDATE,
                () -> archiveGroup(series.groupId()));

        assertThat(answer).isEqualTo("ArchiveGroupResponse");
        assertThat(participantRows(gameId, member.id())).isZero();
        assertThat(gameStatus(gameId)).isEqualTo("CANCELLED");
    }

    @Test
    void archiveGroupInFlight_leaveGroup_waitsOnTheGroupWithoutHoldingTheSeries_thenLeaves() throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);
        materialized(member, series);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveGroup " + series.groupId(),
                () -> groupService.archiveGroup(series.groupId(), principal(admin)),
                GROUP_SHARE_LOCK,
                () -> typename(member, leaveGroup(series)));

        assertThat(answer).isEqualTo("LeaveGroupResponse");
        assertThat(departed(series.groupId(), member.id())).isTrue();
    }

    @Test
    void startGameInFlight_onAGroupGame_archiveGroupWaitsOnTheGroup() throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);
        Long gameId = pastGame(materialized(member, series));

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "startGame " + gameId,
                () -> gameLifecycleService.startGame(gameId, Instant.now(), principal(member)),
                GROUP_UPDATE,
                () -> archiveGroup(series.groupId()));

        assertThat(answer).isEqualTo("ArchiveGroupResponse");
        assertThat(gameStatus(gameId)).isEqualTo("IN_PROGRESS");
    }

    @Test
    void archiveGroupInFlight_startGame_waitsOnTheGroupWithoutHoldingTheGame() throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);
        Long gameId = pastGame(materialized(member, series));

        String answer = waiterBehindThenProbe(
                transactionManager,
                jdbcTemplate,
                "archiveGroup " + series.groupId(),
                () -> groupService.archiveGroup(series.groupId(), principal(admin)),
                GROUP_SHARE_LOCK,
                () -> typename(member, startGame(gameId)),
                () -> assertGameRowFree(transactionManager, gameRepository, jdbcTemplate, gameId));

        assertThat(answer).isEqualTo("RefusedError");
        assertThat(gameStatus(gameId)).isEqualTo("SCHEDULED");
    }

    @Test
    void groupHeldRaw_archiveQueuesFirst_thenMaterialize_waitsOnTheGroupHoldingNoSeries() throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);

        List<String> answers =
                archiveThenWriterBehindARawGroupHolder(series, () -> typename(member, materialize(series)));

        assertThat(answers).containsExactly("ArchiveGroupResponse", "GroupArchivedError");
        assertThat(occurrenceGameStatuses(series)).isEmpty();
        assertThat(seriesStatus(series.seriesId())).isEqualTo("ENDED");
    }

    @Test
    void groupHeldRaw_archiveQueuesFirst_thenLeaveGroup_waitsOnTheGroupHoldingNoSeries() throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);
        Long gameId = materialized(member, series);

        List<String> answers =
                archiveThenWriterBehindARawGroupHolder(series, () -> typename(member, leaveGroup(series)));

        assertThat(answers).containsExactly("ArchiveGroupResponse", "LeaveGroupResponse");
        assertThat(departed(series.groupId(), member.id())).isTrue();
        assertThat(gameStatus(gameId)).isEqualTo("CANCELLED");
    }

    @Test
    void groupHeldRaw_archiveQueuesFirst_thenSeriesMove_waitsOnTheGroupHoldingNoSeries() throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);
        Long gameId = materialized(member, series);

        List<String> answers =
                archiveThenWriterBehindARawGroupHolder(series, () -> typename(admin, moveToRecCenter(series)));

        assertThat(answers).containsExactly("ArchiveGroupResponse", "GroupArchivedError");
        assertThat(placeName(gameId)).isNull();
        assertThat(gameStatus(gameId)).isEqualTo("CANCELLED");
    }

    @Test
    void seriesMoveInFlight_archiveGroupWaitsOnTheGroup_thenCancelsTheMovedGame() throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);
        Long gameId = materialized(member, series);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "updateGameSeries " + series.seriesId(),
                () -> gameSeriesService.updateGameSeries(movedTo("Rec Center", series), principal(admin)),
                GROUP_UPDATE,
                () -> archiveGroup(series.groupId()));

        assertThat(answer).isEqualTo("ArchiveGroupResponse");
        assertThat(placeName(gameId)).isEqualTo("Rec Center");
        assertThat(gameStatus(gameId)).isEqualTo("CANCELLED");
    }

    @Test
    void gameMoveInFlight_seriesMoveWaitsOnTheGame_thenLeavesItWhereItWasMoved() throws Exception {
        Caller member = provisioned("acr-group-member");
        GroupSeries series = groupSeries(member);
        Long gameId = materialized(member, series);
        UpdateGameRequest byHand = new UpdateGameRequest();
        byHand.setId(gameId);
        byHand.setPlace(ArgumentValue.ofNullable(named("A park")));

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "updateGame " + gameId,
                () -> gameService.updateGame(byHand, principal(member)),
                GAMES_IN_ID_ORDER_LOCK,
                () -> typename(admin, moveToRecCenter(series)));

        assertThat(answer).isEqualTo("UpdateGameSeriesResponse");
        assertThat(placeName(gameId)).isEqualTo("A park");
    }

    @Test
    void reportInFlight_archiveWaits_resultLands_thenArchived() throws Exception {
        Competition competition = competition();

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "report " + competition.gameId(),
                () -> gameResultService.report(competition.gameId(), totals(competition), principal(homeCaptain)),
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
    void moveInFlight_archiveWaits_newStartLands_thenArchived() throws Exception {
        Competition competition = competition();
        Instant twoDaysAgo = aDayAgo().minus(1, ChronoUnit.DAYS);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "updateGame " + competition.gameId(),
                () -> gameService.updateGame(startingAt(twoDaysAgo, competition.gameId()), principal(admin)),
                LEAGUE_UPDATE,
                () -> typename(admin, "archiveLeague(leagueId: \"%d\")".formatted(competition.leagueId())));

        assertThat(answer).isEqualTo("ArchiveLeagueResponse");
        assertThat(jdbcTemplate.queryForObject(
                        "select start_date from game where id = ?", Timestamp.class, competition.gameId()))
                .isEqualTo(Timestamp.from(twoDaysAgo));
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void reportInFlight_reportOnAnotherGameDoesNotWait() throws Exception {
        Competition competition = competition();
        Competition secondGame = anotherGame(competition);

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "report " + competition.gameId(),
                        () -> gameResultService.report(
                                competition.gameId(), totals(competition), principal(homeCaptain)))) {
            gate.hold();

            String secondReport = withoutWaiting(
                    pool.submit(() -> typename(homeCaptain, report(secondGame))),
                    "the report on game " + secondGame.gameId());

            assertThat(secondReport).isEqualTo("ReportGameResultResponse");
            gate.release();
        }

        assertThat(resultRows(competition.gameId())).isOne();
        assertThat(resultRows(secondGame.gameId())).isOne();
    }

    @Test
    void scheduleInFlight_archiveWaitsBehindItsShareLock_thenCancelsTheNewGame() throws Exception {
        Competition competition = competition();
        Instant start = threeDaysAhead();

        String scheduled;
        String archived;
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate season = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "season " + competition.seasonId(),
                        () -> jdbcTemplate.queryForObject(
                                "select id from season where id = ? for update", Long.class, competition.seasonId()))) {
            season.hold();
            Future<String> schedule = pool.submit(() -> typename(admin, """
                    createScheduledGame(input: {
                      leagueId: "%d", seasonId: "%d", homeTeamId: "%d", awayTeamId: "%d",
                      localStart: "%s", visibility: PUBLIC
                    })""".formatted(
                            competition.leagueId(),
                            competition.seasonId(),
                            competition.homeTeamId(),
                            competition.awayTeamId(),
                            newYorkClockTime(start))));
            season.awaitWaiterOn(GAME_INSERT);
            Future<String> archiving = pool.submit(() -> archive(competition.leagueId()));
            season.awaitWaiterOn(LEAGUE_UPDATE);
            season.release();
            scheduled = schedule.get(WAITER_SECONDS, TimeUnit.SECONDS);
            archived = archiving.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(scheduled).isEqualTo("CreateScheduledGameResponse");
        assertThat(archived).isEqualTo("ArchiveLeagueResponse, cancelled 1");
        assertThat(jdbcTemplate.queryForList(
                        "select game_status from game where league_id = ? and start_date = ?",
                        String.class,
                        competition.leagueId(),
                        Timestamp.from(start)))
                .containsExactly("CANCELLED");
    }

    @Test
    void moveInFlight_intoTheFuture_archiveWaitsOnTheLeague_thenCancelsTheGame() throws Exception {
        Competition competition = competition();
        Instant newStart = threeDaysAhead();

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "updateGame " + competition.gameId(),
                () -> gameService.updateGame(startingAt(newStart, competition.gameId()), principal(admin)),
                LEAGUE_UPDATE,
                () -> archive(competition.leagueId()));

        assertThat(answer).isEqualTo("ArchiveLeagueResponse, cancelled 1");
        assertThat(startDate(competition.gameId())).isEqualTo(Timestamp.from(newStart));
        assertThat(gameStatus(competition.gameId())).isEqualTo("CANCELLED");
    }

    @Test
    void reportInFlight_onAnUpcomingGame_archiveWaitsOnTheLeague_thenCancelsIt() throws Exception {
        Competition upcoming = upcomingGame(competition());

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "report " + upcoming.gameId(),
                () -> gameResultService.report(upcoming.gameId(), totals(upcoming), principal(homeCaptain)),
                LEAGUE_UPDATE,
                () -> archive(upcoming.leagueId()));

        assertThat(answer).isEqualTo("ArchiveLeagueResponse, cancelled 1");
        assertThat(gameStatus(upcoming.gameId())).isEqualTo("CANCELLED");
        assertThat(jdbcTemplate.queryForObject(
                        "select reported_at is not null and confirmed_at is null from game_result where id = ?",
                        Boolean.class,
                        upcoming.gameId()))
                .isTrue();
    }

    @Test
    void archiveInFlight_moveOfAGameItCancels_waitsOnTheLeague_thenIsRefused() throws Exception {
        Competition upcoming = upcomingGame(competition());
        Timestamp startBefore = startDate(upcoming.gameId());

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + upcoming.leagueId(),
                () -> leagueService.archiveLeague(upcoming.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(
                        admin,
                        "updateGame(input: { id: \"%d\", localStart: \"%s\" })"
                                .formatted(
                                        upcoming.gameId(),
                                        newYorkClockTime(threeDaysAhead().plus(2, ChronoUnit.DAYS)))));

        assertThat(answer).isEqualTo("RefusedError");
        assertThat(gameStatus(upcoming.gameId())).isEqualTo("CANCELLED");
        assertThat(startDate(upcoming.gameId())).isEqualTo(startBefore);
    }

    @Test
    void startGameInFlight_onAnUpcomingGame_archiveWaitsOnTheLeague_thenLeavesItInProgress() throws Exception {
        Competition upcoming = upcomingGame(competition());

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "startGame " + upcoming.gameId(),
                () -> gameLifecycleService.startGame(upcoming.gameId(), Instant.now(), principal(admin)),
                LEAGUE_UPDATE,
                () -> archive(upcoming.leagueId()));

        assertThat(answer).isEqualTo("ArchiveLeagueResponse, cancelled 0");
        assertThat(gameStatus(upcoming.gameId())).isEqualTo("IN_PROGRESS");
        assertThat(leagueStatus(upcoming.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void unfinalizeInFlight_archiveWaitsOnTheLeague_thenArchives_confirmationCleared() throws Exception {
        Competition competition = competition();
        confirmed(competition);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "unfinalizeGameResults " + competition.gameId(),
                () -> gameLifecycleService.unfinalizeGameResults(competition.gameId(), principal(admin)),
                LEAGUE_UPDATE,
                () -> typename(admin, "archiveLeague(leagueId: \"%d\")".formatted(competition.leagueId())));

        assertThat(answer).isEqualTo("ArchiveLeagueResponse");
        assertThat(gameStatus(competition.gameId())).isEqualTo("COMPLETE");
        assertThat(confirmedAtSet(competition.gameId())).isFalse();
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void addToTeamInFlight_archiveWaitsOnTheLeague_thenArchives() throws Exception {
        Competition competition = competition();
        Caller added = provisioned("acr-added");

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "addUserToTeamInstance " + competition.homeTeamInstanceId(),
                () -> gameParticipantService.addUserToTeamInstance(
                        competition.homeTeamInstanceId(), added.id(), principal(admin)),
                LEAGUE_UPDATE,
                () -> typename(admin, "archiveLeague(leagueId: \"%d\")".formatted(competition.leagueId())));

        assertThat(answer).isEqualTo("ArchiveLeagueResponse");
        assertThat(roster(competition.homeTeamInstanceId())).contains(added.id());
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void archive_lowerUpcomingGameHeldRaw_waitsOnIt_holdingNoHigherGame() throws Exception {
        Competition competition = competition();
        Long first = upcomingGame(competition).gameId();
        Long second = upcomingGame(competition).gameId();
        Long lo = Math.min(first, second);
        Long hi = Math.max(first, second);

        String archived;
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate lower = new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, lo)) {
            lower.hold();
            Future<String> archiving = pool.submit(() -> archive(competition.leagueId()));
            lower.awaitWaiterOn(GAMES_IN_ID_ORDER_LOCK);
            assertGameRowFree(transactionManager, gameRepository, jdbcTemplate, hi);
            lower.release();
            archived = archiving.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(archived).isEqualTo("ArchiveLeagueResponse, cancelled 2");
        assertThat(gameStatus(lo)).isEqualTo("CANCELLED");
        assertThat(gameStatus(hi)).isEqualTo("CANCELLED");
    }

    @Test
    void archive_upcomingGameStartedByARawHolder_waitsOnIt_thenSkipsIt() throws Exception {
        Competition upcoming = upcomingGame(competition());

        String archived;
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate started = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "raw start " + upcoming.gameId(),
                        () -> jdbcTemplate.update(
                                "update game set game_status = 'IN_PROGRESS' where id = ?", upcoming.gameId()))) {
            started.hold();
            Future<String> archiving = pool.submit(() -> archive(upcoming.leagueId()));
            started.awaitWaiterOn(GAMES_IN_ID_ORDER_LOCK);
            started.release();
            archived = archiving.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(archived).isEqualTo("ArchiveLeagueResponse, cancelled 0");
        assertThat(gameStatus(upcoming.gameId())).isEqualTo("IN_PROGRESS");
        assertThat(leagueStatus(upcoming.leagueId())).isEqualTo("ARCHIVED");
    }

    @Test
    void seasonAutoCompleteInFlight_archiveWaits_thenSucceeds() throws Exception {
        Competition competition = competition();
        endSeasonTwoDaysAgo(competition);
        AtomicBoolean jobCompleted = new AtomicBoolean();

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "autoCompleteSeason " + competition.seasonId(),
                () -> jobCompleted.set(seasonService.autoCompleteSeason(competition.seasonId(), Instant.now())),
                LEAGUE_UPDATE,
                () -> typename(admin, "archiveLeague(leagueId: \"%d\")".formatted(competition.leagueId())));

        assertThat(jobCompleted).isTrue();
        assertThat(answer).isEqualTo("ArchiveLeagueResponse");
        assertThat(seasonStatus(competition.seasonId())).isEqualTo("COMPLETED");
        assertThat(leagueStatus(competition.leagueId())).isEqualTo("ARCHIVED");
        awaitNoIncompletePublications();
        assertThat(notificationTypenames(homeCaptain)).containsOnlyOnce("SeasonStatusChangedNotification");
    }

    @Test
    void archiveInFlight_seasonAutoComplete_waitsOnTheLeague_thenSkips() throws Exception {
        Competition competition = competition();
        endSeasonTwoDaysAgo(competition);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + competition.leagueId(),
                () -> leagueService.archiveLeague(competition.leagueId(), principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> String.valueOf(seasonService.autoCompleteSeason(competition.seasonId(), Instant.now())));

        assertThat(answer).isEqualTo("false");
        assertThat(seasonStatus(competition.seasonId())).isEqualTo("COMPLETED");
        awaitNoIncompletePublications();
        for (Caller recipient : List.of(admin, homeCaptain)) {
            assertThat(notificationTypenames(recipient)).doesNotContain("SeasonStatusChangedNotification");
        }
    }

    private record Competition(
            Long leagueId,
            Long seasonId,
            Long homeTeamId,
            Long awayTeamId,
            Long gameId,
            Long homeTeamInstanceId,
            Long awayTeamInstanceId) {}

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

    private Competition anotherGame(Competition competition) {
        return gameBetweenTheTeams(competition, aDayAgo());
    }

    private Competition upcomingGame(Competition competition) {
        return gameBetweenTheTeams(competition, threeDaysAhead());
    }

    private Competition gameBetweenTheTeams(Competition competition, Instant start) {
        String gameId = leagues.scheduleGame(
                competition.leagueId().toString(),
                competition.seasonId().toString(),
                competition.homeTeamId().toString(),
                competition.awayTeamId().toString(),
                "PUBLIC",
                start);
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

    private static Instant threeDaysAhead() {
        return Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    }

    private String archive(Long leagueId) {
        GraphQlTester.Response response =
                admin.tester().document("""
                        mutation { archiveLeague(leagueId: "%d") {
                          __typename ... on ArchiveLeagueResponse { cancelledGameCount }
                        } }
                        """.formatted(leagueId)).execute();
        String typename =
                response.path("archiveLeague.__typename").entity(String.class).get();
        if (!typename.equals("ArchiveLeagueResponse")) {
            return typename;
        }
        return typename + ", cancelled "
                + response.path("archiveLeague.cancelledGameCount")
                        .entity(Integer.class)
                        .get();
    }

    private record GroupSeries(Long groupId, Long seriesId, LocalDate firstOccurrence) {}

    private GroupSeries groupSeries(Caller member) {
        GroupTestFixtures groups = new GroupTestFixtures(admin.tester());
        String groupId = groups.createGroup("Race Group");
        groups.addGroupMember(groupId, member.id());
        Long seriesId = Long.parseLong(groups.createSinglesSeries(groupId));
        LocalDate firstOccurrence = jdbcTemplate.queryForObject(
                "select dtstart::date from game_series where id = ?", LocalDate.class, seriesId);
        assertThat(typename(
                        member,
                        "upsertOccurrenceRsvp(input: { seriesId: \"%d\", occurrenceDate: \"%s\", answer: YES })"
                                .formatted(seriesId, firstOccurrence)))
                .isEqualTo("UpsertOccurrenceRsvpResponse");
        return new GroupSeries(Long.parseLong(groupId), seriesId, firstOccurrence);
    }

    private Long materialized(Caller member, GroupSeries series) {
        assertThat(typename(member, materialize(series))).isEqualTo("CreateGameFromSeriesOccurrenceResponse");
        return jdbcTemplate.queryForObject(
                "select id from game where source_series_id = ? and source_occurrence_date = ?",
                Long.class,
                series.seriesId(),
                series.firstOccurrence());
    }

    private Long pastGame(Long gameId) {
        jdbcTemplate.update("update game set start_date = ? where id = ?", Timestamp.from(aDayAgo()), gameId);
        return gameId;
    }

    private static String materialize(GroupSeries series) {
        return "createGameFromSeriesOccurrence(input: { seriesId: \"%d\", occurrenceDate: \"%s\" })"
                .formatted(series.seriesId(), series.firstOccurrence());
    }

    private static String withdraw(GroupSeries series) {
        return "withdrawFromOccurrence(input: { seriesId: \"%d\", occurrenceDate: \"%s\" })"
                .formatted(series.seriesId(), series.firstOccurrence());
    }

    private static String leaveGroup(GroupSeries series) {
        return "leaveGroup(groupId: \"%d\")".formatted(series.groupId());
    }

    private String archiveGroup(Long groupId) {
        return typename(admin, "archiveGroup(groupId: \"%d\")".formatted(groupId));
    }

    private static UpdateGameRequest startingAt(Instant start, Long gameId) {
        UpdateGameRequest request = new UpdateGameRequest();
        request.setId(gameId);
        request.setLocalStart(ArgumentValue.ofNullable(newYorkClockTime(start)));
        return request;
    }

    private static Place named(String name) {
        return new Place(name, null, null, null);
    }

    private static String moveToRecCenter(GroupSeries series) {
        return "updateGameSeries(input: { seriesId: \"%d\", place: { own: { name: \"Rec Center\" } } })"
                .formatted(series.seriesId());
    }

    private static UpdateGameSeriesRequest movedTo(String place, GroupSeries series) {
        return new UpdateGameSeriesRequest(
                series.seriesId(),
                null,
                null,
                ArgumentValue.omitted(),
                null,
                null,
                ArgumentValue.ofNullable(named(place)),
                ArgumentValue.omitted(),
                null,
                null);
    }

    private String placeName(Long gameId) {
        return jdbcTemplate.queryForObject("select place_name from game where id = ?", String.class, gameId);
    }

    private static CreateGameSeriesRequest seriesRequest(Long groupId) {
        return new CreateGameSeriesRequest(
                groupId,
                "Race Run",
                new WeeklyRecurrence(1, Set.of(), null, null),
                LocalDateTime.parse("2030-01-08T19:00"),
                90,
                null,
                new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4),
                null);
    }

    private List<String> archiveThenWriterBehindARawGroupHolder(GroupSeries series, Callable<String> writer)
            throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate group = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "group " + series.groupId(),
                        () -> jdbcTemplate.queryForObject(GROUP_ROW_LOCK, Long.class, series.groupId()))) {
            group.hold();
            Future<String> archiving = pool.submit(() -> archiveGroup(series.groupId()));
            group.awaitWaiterOn(GROUP_UPDATE);
            Future<String> writing = pool.submit(writer);
            group.awaitWaitersOn(GROUP_SHARE_LOCK, 1);
            assertSeriesRowFree(transactionManager, jdbcTemplate, series.seriesId());
            group.release();
            return List.of(
                    archiving.get(WAITER_SECONDS, TimeUnit.SECONDS), writing.get(WAITER_SECONDS, TimeUnit.SECONDS));
        }
    }

    private int participantRows(Long gameId, Long userId) {
        return Collections.frequency(rosters.accountOrNullOnEachSinglesSide(gameId), userId);
    }

    private String rsvpStatus(GroupSeries series, Long userId) {
        return jdbcTemplate.queryForObject(
                "select status from occurrence_rsvp where series_id = ? and local_occurrence_date = ? and user_id = ?",
                String.class,
                series.seriesId(),
                series.firstOccurrence(),
                userId);
    }

    private boolean departed(Long groupId, Long userId) {
        return jdbcTemplate.queryForObject(
                "select departed_at is not null from group_membership where group_id = ? and user_id = ?",
                Boolean.class,
                groupId,
                userId);
    }

    private String seriesStatus(Long seriesId) {
        return jdbcTemplate.queryForObject("select status from game_series where id = ?", String.class, seriesId);
    }

    private List<String> occurrenceGameStatuses(GroupSeries series) {
        return jdbcTemplate.queryForList(
                "select game_status from game where source_series_id = ? and source_occurrence_date = ?",
                String.class,
                series.seriesId(),
                series.firstOccurrence());
    }

    private void endSeasonTwoDaysAgo(Competition competition) {
        assertThat(typename(
                        admin,
                        "updateSeason(input: { seasonId: \"%d\", endDate: \"%s\" })"
                                .formatted(
                                        competition.seasonId(),
                                        LocalDate.now(ZoneOffset.UTC).minusDays(2))))
                .isEqualTo("UpdateSeasonResponse");
    }

    private String seasonStatus(Long seasonId) {
        return jdbcTemplate.queryForObject("select status from season where id = ?", String.class, seasonId);
    }

    private List<String> notificationTypenames(Caller recipient) {
        return recipient
                .tester()
                .document("query { notifications(first: 50) { edges { node { __typename } } } }")
                .execute()
                .path("notifications.edges[*].node.__typename")
                .entityList(String.class)
                .get();
    }

    private void awaitNoIncompletePublications() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .until(() -> jdbcTemplate.queryForObject(
                                "select count(*) from event_publication where completion_date is null", Long.class)
                        == 0L);
    }

    private Timestamp startDate(Long gameId) {
        return jdbcTemplate.queryForObject("select start_date from game where id = ?", Timestamp.class, gameId);
    }

    private static Map<Long, Integer> totals(Competition competition) {
        return Map.of(competition.homeTeamInstanceId(), 90, competition.awayTeamInstanceId(), 80);
    }

    private static String report(Competition competition) {
        return LeagueTestFixtures.report(
                competition.gameId(), competition.homeTeamInstanceId(), 90, competition.awayTeamInstanceId(), 80);
    }

    private void confirmed(Competition competition) {
        assertThat(typename(homeCaptain, report(competition))).isEqualTo("ReportGameResultResponse");
        assertThat(typename(admin, "confirmGameResult(input: { gameId: \"%d\" })".formatted(competition.gameId())))
                .isEqualTo("ConfirmGameResultResponse");
        assertThat(gameStatus(competition.gameId())).isEqualTo("FINALIZED");
    }

    private boolean confirmedAtSet(Long gameId) {
        return jdbcTemplate.queryForObject(
                "select confirmed_at is not null from game_result where id = ?", Boolean.class, gameId);
    }

    private static String startGame(Long gameId) {
        return "startGame(input: { id: \"%d\" })".formatted(gameId);
    }

    private List<Long> roster(Long teamInstanceId) {
        return rosters.membersOfTeam(teamInstanceId);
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

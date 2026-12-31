package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.ArchiveRaceSupport.typename;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static com.wilton.playground.integration.StatsTestClient.REFUSED;
import static com.wilton.playground.integration.StatsTestClient.change;
import static com.wilton.playground.integration.StatsTestClient.outcome;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.repository.GameLockSql;
import com.wilton.playground.core.service.GameResults;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.statistic.service.StatisticService;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class StatEntryResultRaceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private StatisticService statisticService;

    @Autowired
    private GameResults gameResults;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Caller owner;
    private Caller player;
    private Caller opponent;
    private Long gameId;
    private Long redsSideId;
    private Long bluesSideId;
    private Long place;

    @BeforeEach
    void setUpScheduledGameWithAReportedResult() {
        owner = provisioned("ser-owner");
        player = provisioned("ser-player");
        opponent = provisioned("ser-opponent");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(owner.tester());
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Race Org"), "Race League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addMember(leagueId, player.tester(), player.id());
        fixtures.addMember(leagueId, opponent.tester(), opponent.id());
        fixtures.addPlayerToTeam(redsId, fixtures.memberId(leagueId, player.id()));
        fixtures.addPlayerToTeam(bluesId, fixtures.memberId(leagueId, opponent.id()));
        String scheduledId = fixtures.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
        gameId = Long.valueOf(scheduledId);
        redsSideId = Long.valueOf(fixtures.sideId(scheduledId, "Reds"));
        bluesSideId = Long.valueOf(fixtures.sideId(scheduledId, "Blues"));
        fixtures.reportWithScore(player.tester(), scheduledId, redsSideId.toString(), 3, bluesSideId.toString(), 1);
        place = rosters.placeOf(gameId, player.id());
    }

    @Test
    void saveInFlight_disputeWaits_bothCommit() throws Exception {
        StatsSaveRequest request =
                new StatsSaveRequest(gameId, UUID.randomUUID(), List.of(change(place, "assists", 4)));

        String dispute = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "stats save",
                () -> statisticService.saveStats(StatCategory.BASKETBALL, request, principal(player)),
                GameLockSql.SINGLE_GAME,
                () -> typename(opponent, LeagueTestFixtures.dispute(gameId)));

        assertThat(dispute).isEqualTo("DisputeGameResultResponse");
        assertThat(savedAssists()).containsExactly(4);
        assertThat(aResultWaits()).isFalse();
    }

    @Test
    void disputeInFlight_saveWaits_thenIsRefused() throws Exception {
        String save = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "dispute",
                () -> gameResults.dispute(gameId, null, principal(opponent)),
                GameLockSql.GAMES_SHARE_IN_ID_ORDER,
                () -> outcome(saveAssists(player.tester(), place, gameId.toString(), 4)));

        assertThat(save).isEqualTo(REFUSED);
        assertThat(savedAssists()).isEmpty();
        assertThat(aResultWaits()).isFalse();
    }

    @Test
    void confirmingInFlight_aPlayersSaveWaits_thenIsRefused() throws Exception {
        String save = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "confirming",
                () -> gameResults.confirm(gameId, Map.of(redsSideId, 3, bluesSideId, 1), principal(owner)),
                GameLockSql.GAMES_SHARE_IN_ID_ORDER,
                () -> outcome(saveAssists(player.tester(), place, gameId.toString(), 4)));

        assertThat(save).isEqualTo(REFUSED);
        assertThat(savedAssists()).isEmpty();
    }

    private List<Object> savedAssists() {
        return rosters.statsIn("basketball_stats", gameId).stream()
                .map(row -> row.get("assists"))
                .toList();
    }

    private Boolean aResultWaits() {
        return jdbcTemplate.queryForObject(
                "select reported_at is not null from game_result where id = ?", Boolean.class, gameId);
    }

    private Caller provisioned(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        provisionUser(tester);
        return new Caller(tester, getCurrentUserId(tester), sub);
    }
}

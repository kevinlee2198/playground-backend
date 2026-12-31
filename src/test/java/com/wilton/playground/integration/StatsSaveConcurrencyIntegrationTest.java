package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static com.wilton.playground.integration.ArchiveRaceSupport.withoutWaiting;
import static com.wilton.playground.integration.StatsTestClient.SAVED;
import static com.wilton.playground.integration.StatsTestClient.change;
import static com.wilton.playground.integration.StatsTestClient.incremented;
import static com.wilton.playground.integration.StatsTestClient.outcome;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.statistic.service.StatisticService;
import com.wilton.playground.statistic.service.dto.StatIncrement;
import com.wilton.playground.statistic.service.dto.StatsChange;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class StatsSaveConcurrencyIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String STATS_ROW_LOCKS = "hashtextextended";
    private static final int PLAYERS = 5;
    private static final int ROUNDS = 15;

    @Autowired
    private StatisticService statisticService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account owner;
    private PlaygroundPrincipal ownerPrincipal;
    private List<Long> playerIds;
    private String gameId;
    private Long ownersPlace;

    @BeforeEach
    void setUpGameWithAFullTeam() {
        owner = account("ssc-owner");
        ownerPrincipal = principal(new Caller(owner.tester(), owner.id(), "ssc-owner"));
        playerIds = new ArrayList<>(List.of(owner.id()));
        List<LogSide> players = new ArrayList<>(List.of(me()));
        for (int i = 1; i < PLAYERS; i++) {
            Account friend = account("ssc-friend-" + i);
            makeMutualFollows(owner.tester(), owner.id(), friend.tester(), friend.id());
            playerIds.add(friend.id());
            players.add(player(friend));
        }
        gameId = loggedForTheLink(
                owner, BASKETBALL, named("Reds", players.toArray(LogSide[]::new)), named("Blues", guest("Ann")));
        ownersPlace = rosters.placeOf(gameId, owner.id());
    }

    @Test
    void twoFirstSavesOfOneRow_bothSucceed_oneRowRemains() throws Exception {
        String second =
                saveBehind(assists(ownersPlace, 4), () -> outcome(saveAssists(owner.tester(), ownersPlace, gameId, 7)));

        assertThat(second).isEqualTo(SAVED);
        assertThat(rows("assists")).containsExactly(Map.of("assists", 7, "version", 1L));
    }

    @Test
    void twoSavesOfTheSameField_theLaterOneWins_eachRaisesTheVersionByOne() throws Exception {
        saveAssists(owner.tester(), ownersPlace, gameId, 1);

        String second =
                saveBehind(assists(ownersPlace, 4), () -> outcome(saveAssists(owner.tester(), ownersPlace, gameId, 7)));

        assertThat(second).isEqualTo(SAVED);
        assertThat(rows("assists")).containsExactly(Map.of("assists", 7, "version", 2L));
    }

    @Test
    void twoSavesOfDifferentFields_bothAreKept() throws Exception {
        saveAssists(owner.tester(), ownersPlace, gameId, 1);

        String second = saveBehind(
                assists(ownersPlace, 4),
                () -> outcome(
                        save(owner.tester(), StatsMutation.BASKETBALL, gameId, "id", row(ownersPlace, "steals: 3"))));

        assertThat(second).isEqualTo(SAVED);
        assertThat(rows("assists, steals")).containsExactly(Map.of("assists", 4, "steals", 3, "version", 2L));
    }

    @Test
    void twoIncrementsOfOneField_bothCount() throws Exception {
        saveAssists(owner.tester(), ownersPlace, gameId, 1);

        String second = saveBehind(
                new StatsChange(ownersPlace, Map.of(), List.of(new StatIncrement("assists", 2))),
                () -> outcome(save(
                        owner.tester(),
                        StatsMutation.BASKETBALL,
                        gameId,
                        "id",
                        incremented(ownersPlace, "ASSISTS", 3))));

        assertThat(second).isEqualTo(SAVED);
        assertThat(rows("assists")).containsExactly(Map.of("assists", 6, "version", 2L));
    }

    @Test
    void firstSavesOfAWholeTeamInOppositeOrders_neitherFails() throws Exception {
        List<StatsChange> forward = playerIds.stream()
                .map(id -> assists(rosters.placeOf(gameId, id), 4))
                .toList();
        List<StatsChange> backward = forward.reversed();

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < ROUNDS; round++) {
                jdbcTemplate.update("delete from basketball_stats");
                CyclicBarrier together = new CyclicBarrier(2);
                List<Future<?>> saves = List.of(
                        pool.submit(() -> saveTogether(together, forward)),
                        pool.submit(() -> saveTogether(together, backward)));
                for (Future<?> save : saves) {
                    save.get(30, TimeUnit.SECONDS);
                }
                assertThat(rows("assists")).hasSize(PLAYERS).containsOnly(Map.of("assists", 4, "version", 1L));
            }
        }
    }

    @Test
    void savesOfTwoCategoriesForOnePlayer_doNotWaitOnEachOther_andBothAreKept() throws Exception {
        String baseball = loggedForTheLink(
                owner, "{ baseball: { innings: 9 } }", named("Reds", me()), named("Blues", guest("Ann")));
        Long place = rosters.placeOf(baseball, owner.id());
        StatsSaveRequest batting =
                new StatsSaveRequest(Long.valueOf(baseball), UUID.randomUUID(), List.of(change(place, "hits", 2)));

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "batting save",
                        () -> statisticService.saveStats(StatCategory.BASEBALL_BATTING, batting, ownerPrincipal))) {
            gate.hold();

            String pitching = withoutWaiting(
                    pool.submit(() -> save(
                                    owner.tester(),
                                    StatsMutation.BASEBALL_PITCHING,
                                    baseball,
                                    "id",
                                    row(place, "strikeouts: 3"))
                            .path("saveBaseballPitchingStats.__typename")
                            .entity(String.class)
                            .get()),
                    "the pitching save");

            assertThat(pitching).isEqualTo(StatsMutation.BASEBALL_PITCHING.responseType());
        }

        assertThat(jdbcTemplate.queryForList("select hits from baseball_batting_stats", Integer.class))
                .containsExactly(2);
        assertThat(jdbcTemplate.queryForList("select strikeouts from baseball_pitching_stats", Integer.class))
                .containsExactly(3);
    }

    private Void saveTogether(CyclicBarrier together, List<StatsChange> changes) throws Exception {
        together.await(30, TimeUnit.SECONDS);
        statisticService.saveStats(StatCategory.BASKETBALL, requestFor(changes), ownerPrincipal);
        return null;
    }

    private String saveBehind(StatsChange first, Callable<String> second) throws Exception {
        return waiterBehind(
                transactionManager,
                jdbcTemplate,
                "stats save",
                () -> statisticService.saveStats(StatCategory.BASKETBALL, requestFor(List.of(first)), ownerPrincipal),
                STATS_ROW_LOCKS,
                second);
    }

    private StatsSaveRequest requestFor(List<StatsChange> changes) {
        return new StatsSaveRequest(Long.valueOf(gameId), UUID.randomUUID(), changes);
    }

    private static StatsChange assists(Long athleteId, int assists) {
        return change(athleteId, "assists", assists);
    }

    private List<Map<String, Object>> rows(String columns) {
        return jdbcTemplate.queryForList("select " + columns + ", version from basketball_stats");
    }
}

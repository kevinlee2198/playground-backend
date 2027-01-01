package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static com.wilton.playground.integration.StatsTestClient.answer;
import static com.wilton.playground.integration.StatsTestClient.incremented;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.saveAgain;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.statistic.service.StatisticService;
import com.wilton.playground.statistic.service.dto.StatIncrement;
import com.wilton.playground.statistic.service.dto.StatsChange;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.transaction.PlatformTransactionManager;

class StatsSaveRetryIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String STATS_ROW_LOCKS = "hashtextextended";
    private static final String REQUEST_INSERT = "insert into stats_save_request";

    @Autowired
    private StatisticService statisticService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final UUID requestId = UUID.randomUUID();

    private Account owner;
    private Account friend;
    private String gameId;
    private Long ownersPlace;
    private Long friendsPlace;

    @BeforeEach
    void setUpGameOfTwoAccounts() {
        owner = account("ssr-owner");
        friend = account("ssr-friend");
        makeMutualFollows(owner.tester(), owner.id(), friend.tester(), friend.id());
        gameId = gameOfBoth();
        ownersPlace = rosters.placeOf(gameId, owner.id());
        friendsPlace = rosters.placeOf(gameId, friend.id());
    }

    @Test
    void repeatedRequest_countsOnce() {
        assertThat(assistsAfter(owner, incremented(ownersPlace, "ASSISTS", 2))).containsExactly(2);
        assertThat(assistsAfter(owner, incremented(ownersPlace, "ASSISTS", 2))).containsExactly(2);

        assertThat(storedRows()).containsExactly(Map.of("user_id", owner.id(), "assists", 2, "version", 0L));
        assertThat(records()).isEqualTo(1);
    }

    @Test
    void repeatedRequest_returnsTheRowsAsTheyAreNow() {
        String[] changes = {row(ownersPlace, "assists: 3"), row(friendsPlace, "assists: 1")};
        assertThat(assistsAfter(owner, changes)).containsExactly(3, 1);

        save(owner, UUID.randomUUID(), row(ownersPlace, "assists: 2"));

        assertThat(assistsAfter(owner, changes)).containsExactly(2, 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"assists: null", ""})
    void athleteWithoutARow_forWhomNoValueIsLeft_getsNoRow_andARepeatAnswersTheSame(String values) {
        String change = row(friendsPlace, values);

        Map<String, Object> first = answer(save(owner, requestId, change), StatsMutation.BASKETBALL);
        assertThat(first).containsEntry("stats", List.of());
        assertThat(storedRows()).isEmpty();
        assertThat(records()).isEqualTo(1);

        assertThat(answer(save(owner, requestId, change), StatsMutation.BASKETBALL))
                .isEqualTo(first);
        assertThat(storedRows()).isEmpty();
    }

    @Test
    void repeatedRequest_isAnsweredAfterTheGameWasFinalized() {
        assertThat(assistsAfter(friend, row(friendsPlace, "assists: 2"))).containsExactly(2);
        jdbcTemplate.update("update game set game_status = 'COMPLETE' where id = ?", Long.valueOf(gameId));
        jdbcTemplate.update("insert into game_result (id, confirmed_at) values (?, now())", Long.valueOf(gameId));

        assertRefusedError(save(friend, UUID.randomUUID(), row(friendsPlace, "assists: 5")));
        assertThat(assistsAfter(friend, row(friendsPlace, "assists: 2"))).containsExactly(2);
    }

    @Test
    void repeatedRequest_isAnsweredAfterTheLeagueWasArchived() {
        assertThat(assistsAfter(owner, row(ownersPlace, "assists: 2"))).containsExactly(2);
        moveToArchivedLeague();

        assertRefusedError(save(owner, UUID.randomUUID(), row(ownersPlace, "assists: 5")));
        assertThat(assistsAfter(owner, row(ownersPlace, "assists: 2"))).containsExactly(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void repeatedRequest_returnsTheSameRows_alsoOfSomebodyTheSaverIsNowInABlockWith(boolean blockedByTheSaver) {
        String[] changes = {row(ownersPlace, "assists: 2"), row(friendsPlace, "assists: 3")};
        assertThat(assistsAfter(owner, changes)).containsExactly(2, 3);

        block(blockedByTheSaver ? owner : friend, blockedByTheSaver ? friend : owner);

        assertThat(assistsAfter(owner, changes)).containsExactly(2, 3);
        assertThat(storedRows()).hasSize(2);
    }

    @Test
    void idOfAnotherSaverOrAnotherGame_isRefused() {
        assertThat(assistsAfter(owner, row(ownersPlace, "assists: 2"))).containsExactly(2);
        String otherGame = gameOfBoth();

        assertRefusedError(save(friend, requestId, row(friendsPlace, "assists: 1")));
        assertRefusedError(saveAgain(
                owner.tester(),
                StatsMutation.BASKETBALL,
                requestId,
                otherGame,
                "assists",
                row(rosters.placeOf(otherGame, owner.id()), "assists: 1")));

        assertThat(storedRows()).containsExactly(Map.of("user_id", owner.id(), "assists", 2, "version", 0L));
    }

    @Test
    void idOfAnotherCategoryOfTheSameGame_isRefused_andTheSaveAppliesUnderANewId() {
        String baseball = loggedForTheLink(
                owner, "{ baseball: { innings: 9 } }", named("Reds", me()), named("Blues", guest("Ann")));
        Long place = rosters.placeOf(baseball, owner.id());
        String hits = row(place, "hits: 2");
        String strikeouts = row(place, "strikeouts: 3");
        Map<String, Object> batting = answer(saveBatting(baseball, hits), StatsMutation.BASEBALL_BATTING);
        assertThat(batting).containsEntry("stats", List.of(Map.of("hits", 2)));

        assertRefusedError(savePitching(requestId, baseball, strikeouts));
        assertThat(jdbcTemplate.queryForObject("select count(*) from baseball_pitching_stats", Long.class))
                .isZero();

        assertThat(answer(savePitching(UUID.randomUUID(), baseball, strikeouts), StatsMutation.BASEBALL_PITCHING))
                .containsEntry("stats", List.of(Map.of("strikeouts", 3)));
        assertThat(answer(saveBatting(baseball, hits), StatsMutation.BASEBALL_BATTING))
                .isEqualTo(batting);
    }

    @Test
    void idThatIsTaken_isRefusedForAGameTheSaverCannotSee() {
        assertThat(assistsAfter(owner, row(ownersPlace, "assists: 2"))).containsExactly(2);
        jdbcTemplate.update("update game set visibility = 'PRIVATE' where id = ?", Long.valueOf(gameId));
        Account stranger = account("ssr-hidden-stranger");

        assertRefusedError(save(stranger, requestId, row(ownersPlace, "assists: 1")));
    }

    @Test
    void refusedRequest_leavesNoRecord_soItsIdCanStillBeUsed() {
        Account stranger = account("ssr-refused-stranger");
        assertRefusedError(save(owner, requestId, row(ownersPlace, "assists: -1")));
        assertRefusedError(save(stranger, requestId, row(ownersPlace, "assists: 1")));
        assertRefusedError(saveAgain(
                owner.tester(),
                StatsMutation.BASKETBALL,
                requestId,
                "999999999",
                "assists",
                row(ownersPlace, "assists: 1")));
        assertThat(records()).isZero();

        assertThat(assistsAfter(owner, row(ownersPlace, "assists: 1"))).containsExactly(1);
        assertThat(records()).isEqualTo(1);
    }

    @Test
    void repeatWhileTheFirstTryIsStillSaving_waits_andCountsOnce() throws Exception {
        String second = behindTheFirstTry(
                STATS_ROW_LOCKS,
                () -> assistsOf(save(owner, requestId, incremented(ownersPlace, "ASSISTS", 2)))
                        .toString());

        assertThat(second).isEqualTo("[2]");
        assertThat(storedRows()).containsExactly(Map.of("user_id", owner.id(), "assists", 2, "version", 0L));
    }

    @Test
    void sameIdForAnotherPlayerAtTheSameTime_savesNothingAndAnswersAsARepeat() throws Exception {
        String second = behindTheFirstTry(
                REQUEST_INSERT,
                () -> assistsOf(save(owner, requestId, incremented(friendsPlace, "ASSISTS", 2)))
                        .toString());

        assertThat(second).isEqualTo("[]");
        assertThat(storedRows()).containsExactly(Map.of("user_id", owner.id(), "assists", 2, "version", 0L));
    }

    @Test
    void sameIdOfAnotherSaverAtTheSameTime_isRefused() throws Exception {
        behindTheFirstTry(REQUEST_INSERT, () -> {
            assertRefusedError(save(friend, requestId, incremented(friendsPlace, "ASSISTS", 2)));
            return "refused";
        });

        assertThat(storedRows()).containsExactly(Map.of("user_id", owner.id(), "assists", 2, "version", 0L));
    }

    @Test
    void everySave_forgetsUpToAHundredRequestsOlderThanSevenDays_theOldestFirst() {
        jdbcTemplate.update("""
                insert into stats_save_request (id, game_id, saver_id, category, created_at)
                select gen_random_uuid(), ?, ?, 'BASKETBALL', now() - interval '8 days' - n * interval '1 minute'
                from generate_series(1, 101) n
                """, Long.valueOf(gameId), owner.id());
        jdbcTemplate.update("""
                insert into stats_save_request (id, game_id, saver_id, category, created_at)
                values (gen_random_uuid(), ?, ?, 'BASKETBALL', now() - interval '6 days')
                """, Long.valueOf(gameId), owner.id());

        save(owner, UUID.randomUUID(), row(ownersPlace, "assists: 1"));
        assertThat(recordsOlderThan("7 days")).isEqualTo(1);
        assertThat(recordsOlderThan("8 days 1 minute 30 seconds")).isZero();

        save(owner, UUID.randomUUID(), row(ownersPlace, "assists: 1"));
        assertThat(recordsOlderThan("7 days")).isZero();
        assertThat(records()).isEqualTo(3);
    }

    private String behindTheFirstTry(String waitsAt, Callable<String> second) throws Exception {
        PlaygroundPrincipal principal = principal(new Caller(owner.tester(), owner.id(), "ssr-owner"));
        StatsSaveRequest firstTry = new StatsSaveRequest(
                Long.valueOf(gameId),
                requestId,
                List.of(new StatsChange(ownersPlace, Map.of(), List.of(new StatIncrement("assists", 2)))));
        return waiterBehind(
                transactionManager,
                jdbcTemplate,
                "stats save",
                () -> statisticService.saveStats(StatCategory.BASKETBALL, firstTry, principal),
                waitsAt,
                second);
    }

    @Test
    void everySave_leavesAnOldRequestThatAnotherTransactionHasLocked() throws Exception {
        UUID locked = UUID.randomUUID();
        for (UUID old : List.of(locked, UUID.randomUUID())) {
            jdbcTemplate.update("""
                    insert into stats_save_request (id, game_id, saver_id, category, created_at)
                    values (?, ?, ?, 'BASKETBALL', now() - interval '8 days')
                    """, old, Long.valueOf(gameId), owner.id());
        }

        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "old request",
                () -> jdbcTemplate.queryForList("select id from stats_save_request where id = ? for update", locked))) {
            gate.hold();

            assertThat(assistsAfter(owner, row(ownersPlace, "assists: 1"))).containsExactly(1);

            assertThat(jdbcTemplate.queryForList(
                            "select id from stats_save_request where created_at < now() - interval '7 days'",
                            UUID.class))
                    .containsExactly(locked);
        }
    }

    private GraphQlTester.Response save(Account saver, UUID id, String... rows) {
        return saveAgain(saver.tester(), StatsMutation.BASKETBALL, id, gameId, "assists", rows);
    }

    private GraphQlTester.Response saveBatting(String game, String change) {
        return saveAgain(owner.tester(), StatsMutation.BASEBALL_BATTING, requestId, game, "hits", change);
    }

    private GraphQlTester.Response savePitching(UUID id, String game, String change) {
        return saveAgain(owner.tester(), StatsMutation.BASEBALL_PITCHING, id, game, "strikeouts", change);
    }

    private List<Integer> assistsAfter(Account saver, String... rows) {
        return assistsOf(save(saver, requestId, rows));
    }

    private static List<Integer> assistsOf(GraphQlTester.Response response) {
        return response.path("saveBasketballStats.stats[*].assists")
                .entityList(Integer.class)
                .get();
    }

    private String gameOfBoth() {
        String id = createPublicBasketballGameAndGetId(owner.tester());
        assertThat(mutationTypename(owner, RosterMutations.addSide(id, "Reds", owner.id(), friend.id())))
                .isEqualTo(RosterMutations.SIDE_ADDED);
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(id)))
                .isEqualTo("StartGameResponse");
        return id;
    }

    private void moveToArchivedLeague() {
        LeagueTestFixtures fixtures = new LeagueTestFixtures(owner.tester());
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Closed Org"), "Closed League", "PUBLIC");
        new CommunityRows(jdbcTemplate).putInLeague(Long.valueOf(gameId), Long.valueOf(leagueId));
        assertThat(mutationTypename(owner, "archiveLeague(leagueId: %s)".formatted(leagueId)))
                .isEqualTo("ArchiveLeagueResponse");
    }

    private List<Map<String, Object>> storedRows() {
        return rosters.statsIn("basketball_stats", gameId).stream()
                .map(row -> Map.of(
                        "user_id", row.get("user_id"), "assists", row.get("assists"), "version", row.get("version")))
                .toList();
    }

    private Long records() {
        return jdbcTemplate.queryForObject("select count(*) from stats_save_request", Long.class);
    }

    private Long recordsOlderThan(String age) {
        return jdbcTemplate.queryForObject(
                "select count(*) from stats_save_request where created_at < now() - cast(? as interval)",
                Long.class,
                age);
    }
}

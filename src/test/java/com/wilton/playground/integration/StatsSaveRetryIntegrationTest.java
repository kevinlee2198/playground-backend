package com.wilton.playground.integration;

import static com.wilton.playground.common.shared.ViolationCode.OUT_OF_RANGE;
import static com.wilton.playground.common.shared.ViolationCode.REQUEST_ID_REUSED;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static com.wilton.playground.integration.StatsTestClient.GAME_NOT_ALLOWED;
import static com.wilton.playground.integration.StatsTestClient.GAME_READ_ONLY;
import static com.wilton.playground.integration.StatsTestClient.answer;
import static com.wilton.playground.integration.StatsTestClient.assertViolations;
import static com.wilton.playground.integration.StatsTestClient.expecting;
import static com.wilton.playground.integration.StatsTestClient.gameNotFound;
import static com.wilton.playground.integration.StatsTestClient.incremented;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.saveAgain;
import static com.wilton.playground.integration.StatsTestClient.violation;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.exception.InputViolation;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.statistic.service.BasketballStatsService;
import com.wilton.playground.statistic.service.dto.StatIncrement;
import com.wilton.playground.statistic.service.dto.StatsChange;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.transaction.PlatformTransactionManager;

class StatsSaveRetryIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String STATS_ROW_LOCKS = "hashtextextended";
    private static final String REQUEST_INSERT = "insert into stats_save_request";

    @Autowired
    private BasketballStatsService basketballStatsService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final UUID requestId = UUID.randomUUID();

    private Account owner;
    private Account friend;
    private String gameId;

    @BeforeEach
    void setUpGameOfTwoAccounts() {
        owner = account("ssr-owner");
        friend = account("ssr-friend");
        makeMutualFollows(owner.tester(), owner.id(), friend.tester(), friend.id());
        gameId = gameOfBoth();
    }

    @Test
    void repeatedRequest_countsOnce() {
        assertThat(assistsAfter(owner, incremented(owner.id(), "ASSISTS", 2))).containsExactly(2);
        assertThat(assistsAfter(owner, incremented(owner.id(), "ASSISTS", 2))).containsExactly(2);

        assertThat(storedRows()).containsExactly(Map.of("user_id", owner.id(), "assists", 2, "version", 0L));
        assertThat(records()).isEqualTo(1);
    }

    @Test
    void repeatedRequest_returnsTheRowsAsTheyAreNow_andTheRefusalsOfTheFirstTry() {
        assertThat(assistsAfter(owner, row(owner.id(), "assists: 3"), row(friend.id(), "assists: 1")))
                .containsExactly(3, 1);
        UUID refusing = UUID.randomUUID();
        String change = expecting(owner.id(), "assists: 8, steals: 1", "assists: 2");
        List<Map<String, Object>> refused = List.of(Map.of("userId", owner.id().toString(), "field", "assists"));
        assertThat(refusals(save(owner, refusing, change))).isEqualTo(refused);

        save(owner, UUID.randomUUID(), row(owner.id(), "assists: 2"));

        GraphQlTester.Response repeated = save(owner, refusing, change);
        assertThat(assistsOf(repeated)).containsExactly(2);
        assertThat(refusals(repeated)).isEqualTo(refused);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            set: { assists: 8 }, expect: { assists: 2 } | 1
            set: { assists: null }                      | 0
            set: {}                                     | 0
            """)
    void playerWithoutARow_forWhomNoValueIsLeft_getsNoRow_andARepeatAnswersTheSame(String content, int refusals) {
        String change = "{ userId: %s, %s }".formatted(friend.id(), content);

        Map<String, Object> first = answer(save(owner, requestId, change), StatsMutation.BASKETBALL);
        assertThat(first)
                .containsEntry("stats", List.of())
                .containsEntry(
                        "refused",
                        Collections.nCopies(
                                refusals, Map.of("userId", friend.id().toString(), "field", "assists")));
        assertThat(storedRows()).isEmpty();
        assertThat(records()).isEqualTo(1);

        assertThat(answer(save(owner, requestId, change), StatsMutation.BASKETBALL))
                .isEqualTo(first);
        assertThat(storedRows()).isEmpty();
    }

    @Test
    void repeatedRequest_isAnsweredAfterTheGameWasFinalized() {
        assertThat(assistsAfter(friend, row(friend.id(), "assists: 2"))).containsExactly(2);
        jdbcTemplate.update("update game set game_status = 'FINALIZED' where id = ?", Long.valueOf(gameId));

        assertThat(answer(save(friend, UUID.randomUUID(), row(friend.id(), "assists: 5")), StatsMutation.BASKETBALL))
                .isEqualTo(GAME_NOT_ALLOWED);
        assertThat(assistsAfter(friend, row(friend.id(), "assists: 2"))).containsExactly(2);
    }

    @Test
    void repeatedRequest_isAnsweredAfterTheLeagueWasArchived() {
        assertThat(assistsAfter(owner, row(owner.id(), "assists: 2"))).containsExactly(2);
        moveToArchivedLeague();

        assertThat(answer(save(owner, UUID.randomUUID(), row(owner.id(), "assists: 5")), StatsMutation.BASKETBALL))
                .isEqualTo(GAME_READ_ONLY);
        assertThat(assistsAfter(owner, row(owner.id(), "assists: 2"))).containsExactly(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void repeatedRequest_leavesOutTheRowOfAPlayerTheSaverIsNowInABlockWith(boolean blockedByTheSaver) {
        String[] changes = {row(owner.id(), "assists: 2"), row(friend.id(), "assists: 3")};
        assertThat(assistsAfter(owner, changes)).containsExactly(2, 3);

        block(blockedByTheSaver ? owner : friend, blockedByTheSaver ? friend : owner);

        assertThat(assistsAfter(owner, changes)).containsExactly(2);
        assertThat(storedRows()).hasSize(2);
    }

    @Test
    void idOfAnotherSaverOrAnotherGame_isRefused_beforeRightsStateAndRules() {
        assertThat(assistsAfter(owner, row(owner.id(), "assists: 2"))).containsExactly(2);
        String otherGame = gameOfBoth();
        Account stranger = account("ssr-stranger");
        InputViolation reused = violation(REQUEST_ID_REUSED, "requestId");

        assertViolations(save(friend, requestId, row(friend.id(), "assists: -1")), StatsMutation.BASKETBALL, reused);
        assertViolations(save(stranger, requestId, row(owner.id(), "assists: 1")), StatsMutation.BASKETBALL, reused);
        assertViolations(
                saveAgain(
                        owner.tester(),
                        StatsMutation.BASKETBALL,
                        requestId,
                        otherGame,
                        "assists",
                        row(owner.id(), "assists: 1")),
                StatsMutation.BASKETBALL,
                reused);

        assertThat(storedRows()).containsExactly(Map.of("user_id", owner.id(), "assists", 2, "version", 0L));
    }

    @Test
    void idOfAnotherCategoryOfTheSameGame_isRefused_andTheSaveAppliesUnderANewId() {
        String baseball =
                loggedPublic(owner, "{ baseball: { innings: 9 } }", named("Reds", me()), named("Blues", guest("Ann")));
        String hits = expecting(owner.id(), "hits: 2, walks: 1", "walks: 5");
        String strikeouts = row(owner.id(), "strikeouts: 3");
        Map<String, Object> batting = answer(saveBatting(baseball, hits), StatsMutation.BASEBALL_BATTING);
        assertThat(batting)
                .containsEntry("stats", List.of(Map.of("hits", 2)))
                .containsEntry("refused", List.of(Map.of("userId", owner.id().toString(), "field", "walks")));

        assertViolations(
                savePitching(requestId, baseball, strikeouts),
                StatsMutation.BASEBALL_PITCHING,
                violation(REQUEST_ID_REUSED, "requestId"));
        assertThat(jdbcTemplate.queryForObject("select count(*) from baseball_pitching_stats", Long.class))
                .isZero();

        assertThat(answer(savePitching(UUID.randomUUID(), baseball, strikeouts), StatsMutation.BASEBALL_PITCHING))
                .containsEntry("stats", List.of(Map.of("strikeouts", 3)));
        assertThat(answer(saveBatting(baseball, hits), StatsMutation.BASEBALL_BATTING))
                .isEqualTo(batting);
    }

    @Test
    void idThatIsTaken_isNotMentionedForAGameTheSaverCannotSee() {
        assertThat(assistsAfter(owner, row(owner.id(), "assists: 2"))).containsExactly(2);
        jdbcTemplate.update("update game set visibility = 'PRIVATE' where id = ?", Long.valueOf(gameId));
        Account stranger = account("ssr-hidden-stranger");

        assertThat(answer(save(stranger, requestId, row(owner.id(), "assists: 1")), StatsMutation.BASKETBALL))
                .isEqualTo(gameNotFound(gameId));
    }

    @Test
    void refusedRequest_leavesNoRecord_soItsIdCanStillBeUsed() {
        Account stranger = account("ssr-refused-stranger");
        assertViolations(
                save(owner, requestId, row(owner.id(), "assists: -1")),
                StatsMutation.BASKETBALL,
                InputViolation.between(List.of("stats", "0", "set", "assists"), OUT_OF_RANGE, 0, 999));
        assertThat(answer(save(stranger, requestId, row(owner.id(), "assists: 1")), StatsMutation.BASKETBALL))
                .isEqualTo(GAME_NOT_ALLOWED);
        assertThat(answer(
                        saveAgain(
                                owner.tester(),
                                StatsMutation.BASKETBALL,
                                requestId,
                                "999999999",
                                "assists",
                                row(owner.id(), "assists: 1")),
                        StatsMutation.BASKETBALL))
                .isEqualTo(gameNotFound("999999999"));
        assertThat(records()).isZero();

        assertThat(assistsAfter(owner, row(owner.id(), "assists: 1"))).containsExactly(1);
        assertThat(records()).isEqualTo(1);
    }

    @Test
    void repeatWhileTheFirstTryIsStillSaving_waits_andCountsOnce() throws Exception {
        String second = behindTheFirstTry(
                STATS_ROW_LOCKS,
                () -> assistsOf(save(owner, requestId, incremented(owner.id(), "ASSISTS", 2)))
                        .toString());

        assertThat(second).isEqualTo("[2]");
        assertThat(storedRows()).containsExactly(Map.of("user_id", owner.id(), "assists", 2, "version", 0L));
    }

    @Test
    void sameIdForAnotherPlayerAtTheSameTime_savesNothingAndAnswersAsARepeat() throws Exception {
        String second = behindTheFirstTry(
                REQUEST_INSERT,
                () -> assistsOf(save(owner, requestId, incremented(friend.id(), "ASSISTS", 2)))
                        .toString());

        assertThat(second).isEqualTo("[]");
        assertThat(storedRows()).containsExactly(Map.of("user_id", owner.id(), "assists", 2, "version", 0L));
    }

    @Test
    void sameIdOfAnotherSaverAtTheSameTime_isRefused() throws Exception {
        behindTheFirstTry(REQUEST_INSERT, () -> {
            assertViolations(
                    save(friend, requestId, incremented(friend.id(), "ASSISTS", 2)),
                    StatsMutation.BASKETBALL,
                    violation(REQUEST_ID_REUSED, "requestId"));
            return "refused";
        });

        assertThat(storedRows()).containsExactly(Map.of("user_id", owner.id(), "assists", 2, "version", 0L));
    }

    @Test
    void everySave_forgetsUpToAHundredRequestsOlderThanSevenDays_theOldestFirst() {
        jdbcTemplate.update("""
                insert into stats_save_request (id, game_id, saver_id, category, created_at)
                select gen_random_uuid(), ?, ?, 'basketball-stats', now() - interval '8 days' - n * interval '1 minute'
                from generate_series(1, 101) n
                """, Long.valueOf(gameId), owner.id());
        jdbcTemplate.update("""
                insert into stats_save_request (id, game_id, saver_id, category, created_at)
                values (gen_random_uuid(), ?, ?, 'basketball-stats', now() - interval '6 days')
                """, Long.valueOf(gameId), owner.id());

        save(owner, UUID.randomUUID(), row(owner.id(), "assists: 1"));
        assertThat(recordsOlderThan("7 days")).isEqualTo(1);
        assertThat(recordsOlderThan("8 days 1 minute 30 seconds")).isZero();

        save(owner, UUID.randomUUID(), row(owner.id(), "assists: 1"));
        assertThat(recordsOlderThan("7 days")).isZero();
        assertThat(records()).isEqualTo(3);
    }

    private String behindTheFirstTry(String waitsAt, Callable<String> second) throws Exception {
        PlaygroundPrincipal principal = principal(new Caller(owner.tester(), owner.id(), "ssr-owner"));
        StatsSaveRequest firstTry = new StatsSaveRequest(
                Long.valueOf(gameId),
                requestId,
                List.of(new StatsChange(owner.id(), Map.of(), List.of(new StatIncrement("assists", 2)), Map.of())));
        return waiterBehind(
                transactionManager,
                jdbcTemplate,
                "stats save",
                () -> basketballStatsService.saveStats(firstTry, principal, null),
                waitsAt,
                second);
    }

    @Test
    void everySave_leavesAnOldRequestThatAnotherTransactionHasLocked() throws Exception {
        UUID locked = UUID.randomUUID();
        for (UUID old : List.of(locked, UUID.randomUUID())) {
            jdbcTemplate.update("""
                    insert into stats_save_request (id, game_id, saver_id, category, created_at)
                    values (?, ?, ?, 'basketball-stats', now() - interval '8 days')
                    """, old, Long.valueOf(gameId), owner.id());
        }

        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "old request",
                () -> jdbcTemplate.queryForList("select id from stats_save_request where id = ? for update", locked))) {
            gate.hold();

            assertThat(assistsAfter(owner, row(owner.id(), "assists: 1"))).containsExactly(1);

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

    private static List<Map<String, Object>> refusals(GraphQlTester.Response response) {
        return response.path("saveBasketballStats.refused").entityList(MAP).get();
    }

    private String gameOfBoth() {
        String id = createPublicBasketballGameAndGetId(owner.tester());
        assertThat(mutationTypename(
                        owner,
                        "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"Reds\", userIds: [%s, %s] } })"
                                .formatted(UUID.randomUUID(), id, owner.id(), friend.id())))
                .isEqualTo("AddGameParticipantResponse");
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(id)))
                .isEqualTo("StartGameResponse");
        return id;
    }

    private void moveToArchivedLeague() {
        LeagueTestFixtures fixtures = new LeagueTestFixtures(owner.tester());
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Closed Org"), "Closed League", "PUBLIC");
        jdbcTemplate.update("update game set league_id = ? where id = ?", Long.valueOf(leagueId), Long.valueOf(gameId));
        assertThat(mutationTypename(owner, "archiveLeague(leagueId: %s)".formatted(leagueId)))
                .isEqualTo("ArchiveLeagueResponse");
    }

    private List<Map<String, Object>> storedRows() {
        return jdbcTemplate.queryForList("select user_id, assists, version from basketball_stats order by user_id");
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

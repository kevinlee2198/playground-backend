package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.REFUSAL;
import static com.wilton.playground.integration.StatsTestClient.answer;
import static com.wilton.playground.integration.StatsTestClient.expecting;
import static com.wilton.playground.integration.StatsTestClient.incremented;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.wilton.playground.statistic.domain.StatField;
import com.wilton.playground.statistic.domain.StatRule;
import com.wilton.playground.statistic.domain.StatSheet;
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.graphql.test.tester.GraphQlTester;

class StatsSaveIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String VOLLEYBALL = "{ volleyball: { format: INDOOR } }";
    private static final String BASEBALL = "{ baseball: { innings: 9 } }";
    private static final String FOOTBALL = "{ football: { format: FLAG_FOOTBALL } }";
    private static final String PICKLEBALL_SINGLES = "{ pickleball: { format: SINGLES } }";

    static Stream<Arguments> everyMutation() {
        return Stream.of(
                arguments(StatsMutation.BASKETBALL, BASKETBALL, "assists: 2"),
                arguments(StatsMutation.PICKLEBALL, PICKLEBALL_SINGLES, "aces: 2"),
                arguments(StatsMutation.TENNIS, TENNIS_SINGLES, "aces: 2"),
                arguments(StatsMutation.VOLLEYBALL, VOLLEYBALL, "kills: 2"),
                arguments(StatsMutation.BASEBALL_BATTING, BASEBALL, "hits: 2"),
                arguments(StatsMutation.BASEBALL_PITCHING, BASEBALL, "strikeouts: 2"),
                arguments(StatsMutation.BASEBALL_FIELDING, BASEBALL, "putouts: 2"),
                arguments(StatsMutation.FOOTBALL_OFFENSIVE, FOOTBALL, "completions: 2"),
                arguments(StatsMutation.FOOTBALL_DEFENSIVE, FOOTBALL, "soloTackles: 2"),
                arguments(StatsMutation.FOOTBALL_SPECIAL_TEAMS, FOOTBALL, "punts: 2"));
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void version_startsAtZero_andGoesUpByOneOnEverySave_alsoWhenNothingChanged(
            StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-version-owner");
        String gameId = loggedGame(owner, sport);

        for (int expected = 0; expected <= 2; expected++) {
            assertThat(saved(owner, mutation, gameId, "version", values)).containsEntry("version", expected);
        }
    }

    static Stream<Arguments> everySheet() {
        return Stream.of(
                arguments(StatsMutation.BASKETBALL, BASKETBALL, BasketballStats.SHEET),
                arguments(StatsMutation.PICKLEBALL, PICKLEBALL_SINGLES, PickleballStats.SHEET),
                arguments(StatsMutation.TENNIS, TENNIS_SINGLES, TennisStats.SHEET),
                arguments(StatsMutation.VOLLEYBALL, VOLLEYBALL, VolleyballStats.SHEET),
                arguments(StatsMutation.BASEBALL_BATTING, BASEBALL, BaseballBattingStats.SHEET),
                arguments(StatsMutation.BASEBALL_PITCHING, BASEBALL, BaseballPitchingStats.SHEET),
                arguments(StatsMutation.BASEBALL_FIELDING, BASEBALL, BaseballFieldingStats.SHEET),
                arguments(StatsMutation.FOOTBALL_OFFENSIVE, FOOTBALL, FootballOffensiveStats.SHEET),
                arguments(StatsMutation.FOOTBALL_DEFENSIVE, FOOTBALL, FootballDefensiveStats.SHEET),
                arguments(StatsMutation.FOOTBALL_SPECIAL_TEAMS, FOOTBALL, FootballSpecialTeamsStats.SHEET));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everySheet")
    void everyField_isStoredAndReadUnderItsOwnName(StatsMutation mutation, String sport, StatSheet<?> sheet) {
        Account owner = account("ssi-fields-owner");
        String gameId = loggedGame(owner, sport);
        Map<String, Object> values = differentValues(sheet);
        assertThat(values.values()).doesNotHaveDuplicates();
        String entered = values.entrySet().stream()
                .map(value -> value.getKey() + ": " + value.getValue())
                .collect(Collectors.joining(", "));

        saved(owner, mutation, gameId, "id", entered);

        assertThat(read(owner, mutation, gameId, String.join(" ", values.keySet())))
                .isEqualTo(values);
    }

    private static Map<String, Object> differentValues(StatSheet<?> sheet) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (StatField<?> field : sheet.fields()) {
            int position = values.size() + 1;
            values.put(
                    field.name(),
                    switch (field.kind()) {
                        case COUNT -> position;
                        case SIGNED_YARDS -> -position;
                        case INNINGS -> position + 0.1;
                        case FLAG -> null;
                    });
        }
        for (StatRule rule : sheet.rules().reversed()) {
            switch (rule) {
                case StatRule.NotMore notMore ->
                    values.put(
                            notMore.limit(),
                            100
                                    + notMore.parts().stream()
                                            .mapToInt(part -> (Integer) values.get(part))
                                            .sum());
                case StatRule.AtMostOne atMostOne -> {
                    values.put(atMostOne.parts().get(0), true);
                    values.put(atMostOne.parts().get(1), false);
                }
            }
        }
        return values;
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void duplicateOrAbsentPlayer_isRefused_andNothingIsSaved(StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-rows-owner");
        Account stranger = account("ssi-rows-stranger");
        String gameId = loggedGame(owner, sport);
        String ownRow = row(owner.id(), values);

        assertRefusedError(save(owner.tester(), mutation, gameId, "id", ownRow, ownRow));
        assertRefusedError(save(owner.tester(), mutation, gameId, "id", ownRow, row(stranger.id(), values)));

        assertThat(saved(owner, mutation, gameId, "version", values)).containsEntry("version", 0);
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void gameOfAnotherSport_isRefused(StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-sport-owner");
        String gameId = loggedGame(owner, sport.equals(BASKETBALL) ? VOLLEYBALL : BASKETBALL);

        assertRefusedError(save(owner.tester(), mutation, gameId, "id", row(owner.id(), values)));
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void saverWithoutTheRight_isRefused(StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-role-owner");
        Account stranger = account("ssi-role-stranger");
        String gameId = startedPublicGame(owner, sport);

        assertRefusedError(save(stranger.tester(), mutation, gameId, "id", row(owner.id(), values)));
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void gameOfAnArchivedLeagueOrGroup_isRefused(StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-archived-owner");
        String ofLeague = startedPublicGame(owner, sport);
        String ofGroup = startedPublicGame(owner, sport);
        moveToArchivedLeague(owner, ofLeague);
        moveToArchivedGroup(owner, ofGroup);

        for (String gameId : List.of(ofLeague, ofGroup)) {
            assertRefusedError(save(owner.tester(), mutation, gameId, "id", row(owner.id(), values)));
        }
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void hiddenAndAbsentGame_areAnsweredAlike(StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-hidden-owner");
        Account stranger = account("ssi-hidden-stranger");
        String gameId = loggedGame(owner, sport);

        assertThat(answer(save(stranger.tester(), mutation, gameId, "id", row(owner.id(), values)), mutation))
                .isEqualTo(
                        answer(save(stranger.tester(), mutation, "999999999", "id", row(owner.id(), values)), mutation))
                .isEqualTo(REFUSAL);
    }

    @Test
    void moreThan200Rows_areRefused() {
        Account owner = account("ssi-cap-owner");
        String gameId = loggedGame(owner, BASKETBALL);
        String[] rows = LongStream.rangeClosed(1, 201)
                .mapToObj(id -> row(id, "assists: 1"))
                .toArray(String[]::new);

        assertRefusedError(save(owner.tester(), StatsMutation.BASKETBALL, gameId, "id", rows));
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void noRows_areRefused(StatsMutation mutation, String sport) {
        Account owner = account("ssi-empty-owner");
        String gameId = loggedGame(owner, sport);

        assertRefusedError(save(owner.tester(), mutation, gameId, "id"));
    }

    @Test
    void malformedRequestId_isABadRequest_thatDoesNotRepeatTheValue() {
        Account owner = account("ssi-bad-id-owner");
        String gameId = loggedGame(owner, BASKETBALL);

        owner.tester()
                .document(
                        "mutation { saveBasketballStats(input: { gameId: %s, requestId: \"not-a-uuid\", stats: [] }) { __typename } }"
                                .formatted(gameId))
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors).singleElement().satisfies(error -> {
                    assertThat(error.getExtensions()).containsEntry("classification", "BAD_REQUEST");
                    assertThat(error.getMessage()).doesNotContain("not-a-uuid");
                }));
    }

    @Nested
    class Changes {

        private static final String VALUES = "assists steals blocks";

        private Account owner;
        private String gameId;

        @BeforeEach
        void setUpGame() {
            owner = account("ssi-changes-owner");
            gameId = loggedGame(owner, BASKETBALL);
        }

        @Test
        void increments_addToTheCurrentValue_andAnEmptyOneCountsAsZero() {
            saved(owner, StatsMutation.BASKETBALL, gameId, "id", "assists: 4");

            assertThat(changed("{ userId: %s, increments: [{ field: ASSISTS, by: 2 }, { field: STEALS, by: 1 }, "
                                    .formatted(owner.id())
                            + "{ field: ASSISTS, by: -1 }], set: { blocks: 3 } }"))
                    .isEqualTo(Map.of("assists", 5, "steals", 1, "blocks", 3));
        }

        @Test
        void inningsPitched_areEnteredInTenths_andIncrementedInOuts() {
            String baseballGameId = loggedGame(owner, BASEBALL);
            saved(owner, StatsMutation.BASEBALL_PITCHING, baseballGameId, "id", "inningsPitched: 6.2");

            GraphQlTester.Response oneOutMore = save(
                    owner.tester(),
                    StatsMutation.BASEBALL_PITCHING,
                    baseballGameId,
                    "inningsPitched",
                    incremented(owner.id(), "INNINGS_PITCHED", 1));

            assertThat(onlyRow(oneOutMore, StatsMutation.BASEBALL_PITCHING)).containsEntry("inningsPitched", 7.0);
            GraphQlTester.Response expected = save(
                    owner.tester(),
                    StatsMutation.BASEBALL_PITCHING,
                    baseballGameId,
                    "inningsPitched",
                    expecting(owner.id(), "inningsPitched: 7.1", "inningsPitched: 7.0"));
            assertThat(onlyRow(expected, StatsMutation.BASEBALL_PITCHING)).containsEntry("inningsPitched", 7.1);
        }

        @Test
        void fieldThatNoLongerHoldsWhatWasExpected_isRefused_andTheRestOfTheRowIsSaved() {
            saved(owner, StatsMutation.BASKETBALL, gameId, "id", "assists: 4");

            GraphQlTester.Response response = save(
                    owner.tester(),
                    StatsMutation.BASKETBALL,
                    gameId,
                    VALUES,
                    expecting(owner.id(), "assists: 9, steals: 2, blocks: 1", "assists: 3, steals: null"));

            assertThat(onlyRow(response, StatsMutation.BASKETBALL))
                    .isEqualTo(Map.of("assists", 4, "steals", 2, "blocks", 1));
            response.path("saveBasketballStats.refused")
                    .entityList(MAP)
                    .containsExactly(Map.of("userId", owner.id().toString(), "field", "assists"));
        }

        @Test
        void expectingAnEmptyValue_refusesAFieldThatHasOne() {
            saved(owner, StatsMutation.BASKETBALL, gameId, "id", "assists: 0");

            save(
                            owner.tester(),
                            StatsMutation.BASKETBALL,
                            gameId,
                            VALUES,
                            expecting(owner.id(), "assists: 9", "assists: null"))
                    .path("saveBasketballStats.refused[*].field")
                    .entityList(String.class)
                    .containsExactly("assists");
        }

        private Map<String, Object> changed(String row) {
            return onlyRow(
                    save(owner.tester(), StatsMutation.BASKETBALL, gameId, VALUES, row), StatsMutation.BASKETBALL);
        }
    }

    @Nested
    class Rules {

        static Stream<Arguments> oneBrokenRulePerSheetRule() {
            return Stream.of(
                    arguments(StatsMutation.BASKETBALL, BASKETBALL, "twoPointersMade: 4, twoPointersAttempted: 3"),
                    arguments(StatsMutation.BASKETBALL, BASKETBALL, "threePointersMade: 2, threePointersAttempted: 1"),
                    arguments(StatsMutation.BASKETBALL, BASKETBALL, "freeThrowsMade: 2, freeThrowsAttempted: 1"),
                    arguments(StatsMutation.TENNIS, TENNIS_SINGLES, "firstServesIn: 2, firstServeAttempts: 1"),
                    arguments(
                            StatsMutation.TENNIS, TENNIS_SINGLES, "firstServePointsWon: 2, firstServePointsPlayed: 1"),
                    arguments(
                            StatsMutation.TENNIS,
                            TENNIS_SINGLES,
                            "secondServePointsWon: 2, secondServePointsPlayed: 1"),
                    arguments(
                            StatsMutation.TENNIS,
                            TENNIS_SINGLES,
                            "breakPointsConverted: 5, breakPointOpportunities: 2"),
                    arguments(StatsMutation.TENNIS, TENNIS_SINGLES, "breakPointsSaved: 2, breakPointsFaced: 1"),
                    arguments(StatsMutation.TENNIS, TENNIS_SINGLES, "returnPointsWon: 2, returnPointsPlayed: 1"),
                    arguments(StatsMutation.VOLLEYBALL, VOLLEYBALL, "kills: 3, attackErrors: 3, attackAttempts: 5"),
                    arguments(StatsMutation.BASEBALL_BATTING, BASEBALL, "hits: 3, atBats: 2"),
                    arguments(StatsMutation.BASEBALL_BATTING, BASEBALL, "homeRuns: 3, hits: 2"),
                    arguments(StatsMutation.BASEBALL_PITCHING, BASEBALL, "earnedRuns: 3, runsAllowed: 2"),
                    arguments(StatsMutation.BASEBALL_PITCHING, BASEBALL, "win: true, loss: true"),
                    arguments(StatsMutation.FOOTBALL_OFFENSIVE, FOOTBALL, "completions: 2, passAttempts: 1"),
                    arguments(StatsMutation.FOOTBALL_OFFENSIVE, FOOTBALL, "fumblesLost: 2, fumbles: 1"),
                    arguments(StatsMutation.FOOTBALL_OFFENSIVE, FOOTBALL, "receptions: 2, targets: 1"),
                    arguments(
                            StatsMutation.FOOTBALL_SPECIAL_TEAMS,
                            FOOTBALL,
                            "fieldGoalsMade: 2, fieldGoalsAttempted: 1"),
                    arguments(
                            StatsMutation.FOOTBALL_SPECIAL_TEAMS,
                            FOOTBALL,
                            "extraPointsMade: 2, extraPointsAttempted: 1"));
        }

        static Stream<Arguments> valuesOfTheWrongFormOrOutOfAWiderRange() {
            return Stream.of(
                    arguments(StatsMutation.BASEBALL_PITCHING, BASEBALL, "inningsPitched: 6.5"),
                    arguments(StatsMutation.FOOTBALL_OFFENSIVE, FOOTBALL, "rushingYards: -100"));
        }

        @ParameterizedTest
        @MethodSource({"oneBrokenRulePerSheetRule", "valuesOfTheWrongFormOrOutOfAWiderRange"})
        void brokenRule_isRefused_andTheStoredRowIsUnchanged(StatsMutation mutation, String sport, String values) {
            Account owner = account("ssi-rule-owner");
            String gameId = loggedGame(owner, sport);
            String selection = "version, " + values.replaceAll(": [^,]+", "");
            Map<String, Object> stored = saved(owner, mutation, gameId, selection, validValueOf(mutation));

            assertRefusedError(save(owner.tester(), mutation, gameId, "id", row(owner.id(), values)));

            assertThat(read(owner, mutation, gameId, selection)).isEqualTo(stored);
        }

        @ParameterizedTest
        @MethodSource("com.wilton.playground.integration.StatsSaveIntegrationTest#everyMutation")
        void valuesOutOfRange_areRefusedInEveryCategory(StatsMutation mutation, String sport, String values) {
            Account owner = account("ssi-range-owner");
            String gameId = loggedGame(owner, sport);
            String field = values.substring(0, values.indexOf(':'));

            for (String outside : List.of("-1", "1000")) {
                assertRefusedError(
                        save(owner.tester(), mutation, gameId, "id", row(owner.id(), field + ": " + outside)));
            }
        }

        @Test
        void oneBadValue_isRefused_andNoOtherRowIsSaved() {
            Account owner = account("ssi-all-owner");
            Account friend = account("ssi-all-friend");
            makeMutualFollows(owner.tester(), owner.id(), friend.tester(), friend.id());
            String gameId =
                    loggedPublic(owner, BASKETBALL, named("Reds", me(), player(friend)), named("Blues", guest("Ann")));

            assertRefusedError(save(
                    owner.tester(),
                    StatsMutation.BASKETBALL,
                    gameId,
                    "id",
                    row(owner.id(), "assists: 1"),
                    row(friend.id(), "assists: -1")));

            assertThat(jdbcTemplate.queryForObject(
                            "select count(*) from basketball_stats where game_id = ?",
                            Long.class,
                            Long.valueOf(gameId)))
                    .isZero();
        }

        @Test
        void ruleBrokenAgainstAStoredValue_isRefused_andTheStoredRowIsUnchanged() {
            Account owner = account("ssi-stored-owner");
            String gameId = loggedGame(owner, BASKETBALL);
            String selection = "version freeThrowsMade freeThrowsAttempted";
            Map<String, Object> stored = saved(
                    owner, StatsMutation.BASKETBALL, gameId, selection, "freeThrowsMade: 4, freeThrowsAttempted: 4");

            assertRefusedError(save(
                    owner.tester(),
                    StatsMutation.BASKETBALL,
                    gameId,
                    "id",
                    incremented(owner.id(), "FREE_THROWS_MADE", 1)));
            assertRefusedError(save(
                    owner.tester(), StatsMutation.BASKETBALL, gameId, "id", row(owner.id(), "freeThrowsAttempted: 3")));

            assertThat(read(owner, StatsMutation.BASKETBALL, gameId, selection)).isEqualTo(stored);
        }

        @ParameterizedTest
        @MethodSource("com.wilton.playground.integration.StatsSaveIntegrationTest#everyMutation")
        void changeThatContradictsItself_isRefused_andNothingIsSaved(
                StatsMutation mutation, String sport, String values) {
            Account owner = account("ssi-contradiction-owner");
            String gameId = loggedGame(owner, sport);
            String field = values.substring(0, values.indexOf(':'));
            String enumField = field.replaceAll("([A-Z])", "_$1").toUpperCase();

            assertRefusedError(save(
                    owner.tester(),
                    mutation,
                    gameId,
                    "id",
                    "{ userId: %s, set: { %s }, increments: [{ field: %s, by: 1 }] }"
                            .formatted(owner.id(), values, enumField)));
            assertRefusedError(save(
                    owner.tester(),
                    mutation,
                    gameId,
                    "id",
                    "{ userId: %s, expect: { %s } }".formatted(owner.id(), values)));

            assertThat(saved(owner, mutation, gameId, "version", values)).containsEntry("version", 0);
        }
    }

    @Nested
    class DerivedValues {

        @Test
        void basketball() {
            Account owner = account("ssi-derived-basketball");
            String gameId = loggedGame(owner, BASKETBALL);
            String derived =
                    "points totalRebounds fieldGoalsMade fieldGoalsAttempted fieldGoalPercentage freeThrowPercentage";

            assertThat(saved(owner, StatsMutation.BASKETBALL, gameId, derived, "assists: 1"))
                    .containsEntry("points", null)
                    .containsEntry("totalRebounds", null)
                    .containsEntry("fieldGoalsMade", null);
            assertThat(saved(
                            owner,
                            StatsMutation.BASKETBALL,
                            gameId,
                            derived,
                            "twoPointersMade: 3, twoPointersAttempted: 6, freeThrowsMade: 1, freeThrowsAttempted: 1"))
                    .containsEntry("points", 7)
                    .containsEntry("fieldGoalsMade", 3)
                    .containsEntry("fieldGoalPercentage", 0.5)
                    .containsEntry("freeThrowPercentage", 1.0);
            assertThat(saved(owner, StatsMutation.BASKETBALL, gameId, derived, "freeThrowsAttempted: 4"))
                    .containsEntry("points", 7)
                    .containsEntry("freeThrowPercentage", 0.25);
            assertThat(saved(owner, StatsMutation.BASKETBALL, gameId, derived, "offensiveRebounds: 2"))
                    .containsEntry("totalRebounds", 2);
            assertThat(saved(
                            owner,
                            StatsMutation.BASKETBALL,
                            gameId,
                            derived,
                            "twoPointersMade: null, twoPointersAttempted: null, freeThrowsMade: null"))
                    .containsEntry("points", null)
                    .containsEntry("fieldGoalsMade", null)
                    .containsEntry("fieldGoalsAttempted", null)
                    .containsEntry("fieldGoalPercentage", null)
                    .containsEntry("freeThrowPercentage", null);
        }

        @Test
        void volleyball() {
            Account owner = account("ssi-derived-volleyball");
            String gameId = loggedGame(owner, VOLLEYBALL);

            assertThat(saved(owner, StatsMutation.VOLLEYBALL, gameId, "points", "kills: 3, aces: 1"))
                    .containsEntry("points", 4);
            assertThat(saved(owner, StatsMutation.VOLLEYBALL, gameId, "points", "blocks: 2"))
                    .containsEntry("points", 6);
            assertThat(saved(
                            owner, StatsMutation.VOLLEYBALL, gameId, "points", "kills: null, aces: null, blocks: null"))
                    .containsEntry("points", null);
        }

        @Test
        void baseball() {
            Account owner = account("ssi-derived-baseball");
            String gameId = loggedGame(owner, BASEBALL);

            saved(owner, StatsMutation.BASEBALL_BATTING, gameId, "id", "hits: 2, atBats: 4");
            assertThat(saved(owner, StatsMutation.BASEBALL_BATTING, gameId, "battingAverage", "atBats: 8"))
                    .containsEntry("battingAverage", 0.25);
            saved(owner, StatsMutation.BASEBALL_PITCHING, gameId, "id", "earnedRuns: 2, inningsPitched: 9.0");
            assertThat(saved(owner, StatsMutation.BASEBALL_PITCHING, gameId, "era", "inningsPitched: 3.0"))
                    .containsEntry("era", 6.0);
            saved(owner, StatsMutation.BASEBALL_FIELDING, gameId, "id", "putouts: 2, assists: 1, errors: 0");
            assertThat(saved(owner, StatsMutation.BASEBALL_FIELDING, gameId, "fieldingPercentage", "errors: 1"))
                    .containsEntry("fieldingPercentage", 0.75);
        }
    }

    @Nested
    class TennisBreakPoints {

        private static final String BREAK_POINTS =
                "breakPointsConverted breakPointOpportunities breakPointsSaved breakPointsFaced";
        private static final String ALL_FOUR =
                "breakPointsConverted: 3, breakPointOpportunities: 8, breakPointsSaved: 5, breakPointsFaced: 6";

        @Test
        void save_returnsAllFour_andSoDoesALaterRead() {
            Account owner = account("ssi-break-points");
            String gameId = loggedGame(owner, TENNIS_SINGLES);

            assertThat(saved(owner, StatsMutation.TENNIS, gameId, BREAK_POINTS, ALL_FOUR))
                    .isEqualTo(breakPoints(3, 8, 5, 6));
            assertThat(read(owner, gameId)).isEqualTo(breakPoints(3, 8, 5, 6));
        }

        @Test
        void omittedKeepsTheStoredValue_andNullClearsIt() {
            Account owner = account("ssi-break-points-patch");
            String gameId = loggedGame(owner, TENNIS_SINGLES);
            saved(owner, StatsMutation.TENNIS, gameId, "id", ALL_FOUR);

            saved(owner, StatsMutation.TENNIS, gameId, "id", "breakPointsConverted: 4, breakPointsFaced: 7");
            assertThat(read(owner, gameId)).isEqualTo(breakPoints(4, 8, 5, 7));

            saved(owner, StatsMutation.TENNIS, gameId, "id", "breakPointOpportunities: null, breakPointsSaved: null");
            assertThat(read(owner, gameId)).isEqualTo(breakPoints(4, null, null, 7));
        }

        private static Map<String, Object> breakPoints(
                Integer converted, Integer opportunities, Integer saved, Integer faced) {
            Map<String, Object> breakPoints = new HashMap<>();
            breakPoints.put("breakPointsConverted", converted);
            breakPoints.put("breakPointOpportunities", opportunities);
            breakPoints.put("breakPointsSaved", saved);
            breakPoints.put("breakPointsFaced", faced);
            return breakPoints;
        }

        private static Map<String, Object> read(Account viewer, String gameId) {
            return StatsSaveIntegrationTest.read(viewer, StatsMutation.TENNIS, gameId, BREAK_POINTS);
        }
    }

    private String loggedGame(Account owner, String sport) {
        boolean singles = sport.contains("SINGLES");
        return loggedPublic(
                owner,
                sport,
                singles ? me() : named("Reds", me()),
                singles ? guest("Ann") : named("Blues", guest("Ann")));
    }

    private static String startedPublicGame(Account owner, String sport) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: %s)"
                        .formatted(sport.replaceFirst(
                                "^\\{ (\\w+): (\\{.*}) }$",
                                "{ $1: { requestId: \"%s\", startDate: \"2026-04-01T18:00:00Z\", visibility: PUBLIC, metadata: $2 } }"
                                        .formatted(UUID.randomUUID()))),
                "... on CreateGameResponse { game { id } }");
        String gameId = (String) map(created.get("game")).get("id");
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        return gameId;
    }

    private void moveToArchivedLeague(Account admin, String gameId) {
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin.tester());
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Closed Org"), "Closed League", "PUBLIC");
        jdbcTemplate.update("update game set league_id = ? where id = ?", Long.valueOf(leagueId), Long.valueOf(gameId));
        assertThat(mutationTypename(admin, "archiveLeague(leagueId: %s)".formatted(leagueId)))
                .isEqualTo("ArchiveLeagueResponse");
    }

    private void moveToArchivedGroup(Account admin, String gameId) {
        String groupId = new GroupTestFixtures(admin.tester()).createGroup("Closed Group");
        jdbcTemplate.update("update game set group_id = ? where id = ?", Long.valueOf(groupId), Long.valueOf(gameId));
        assertThat(mutationTypename(admin, "archiveGroup(groupId: %s)".formatted(groupId)))
                .isEqualTo("ArchiveGroupResponse");
    }

    private static Map<String, Object> saved(
            Account player, StatsMutation mutation, String gameId, String selection, String values) {
        return onlyRow(save(player.tester(), mutation, gameId, selection, row(player.id(), values)), mutation);
    }

    private static Map<String, Object> read(Account viewer, StatsMutation mutation, String gameId, String selection) {
        return viewer.tester()
                .document("query { %s(input: { gameIds: [%s] }, first: 10) { edges { node { %s } } } }"
                        .formatted(mutation.queryField(), gameId, selection))
                .execute()
                .path(mutation.queryField() + ".edges[0].node")
                .entity(MAP)
                .get();
    }

    private static String validValueOf(StatsMutation mutation) {
        return everyMutation()
                .map(Arguments::get)
                .filter(arguments -> arguments[0] == mutation)
                .map(arguments -> (String) arguments[2])
                .findFirst()
                .orElseThrow();
    }

    private static Map<String, Object> onlyRow(GraphQlTester.Response response, StatsMutation mutation) {
        return response.path(mutation.field() + ".stats[0]").entity(MAP).get();
    }
}

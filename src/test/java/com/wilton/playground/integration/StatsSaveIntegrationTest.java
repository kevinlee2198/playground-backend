package com.wilton.playground.integration;

import static com.wilton.playground.common.shared.ViolationCode.ATTACKS_EXCEED_ATTEMPTS;
import static com.wilton.playground.common.shared.ViolationCode.CONFLICTING_CHANGE;
import static com.wilton.playground.common.shared.ViolationCode.DUPLICATE;
import static com.wilton.playground.common.shared.ViolationCode.EARNED_RUNS_EXCEED_RUNS;
import static com.wilton.playground.common.shared.ViolationCode.EXPECT_WITHOUT_SET;
import static com.wilton.playground.common.shared.ViolationCode.EXTRA_BASE_HITS_EXCEED_HITS;
import static com.wilton.playground.common.shared.ViolationCode.FUMBLES_LOST_EXCEED_FUMBLES;
import static com.wilton.playground.common.shared.ViolationCode.HITS_EXCEED_AT_BATS;
import static com.wilton.playground.common.shared.ViolationCode.INVALID_FORMAT;
import static com.wilton.playground.common.shared.ViolationCode.MADE_EXCEEDS_ATTEMPTED;
import static com.wilton.playground.common.shared.ViolationCode.MORE_THAN_ONE_DECISION;
import static com.wilton.playground.common.shared.ViolationCode.NOT_PART_OF_TARGET;
import static com.wilton.playground.common.shared.ViolationCode.OUT_OF_RANGE;
import static com.wilton.playground.common.shared.ViolationCode.RECEPTIONS_EXCEED_TARGETS;
import static com.wilton.playground.common.shared.ViolationCode.TOO_FEW;
import static com.wilton.playground.common.shared.ViolationCode.TOO_MANY;
import static com.wilton.playground.common.shared.ViolationCode.WRONG_SPORT;
import static com.wilton.playground.integration.StatsTestClient.GAME_NOT_ALLOWED;
import static com.wilton.playground.integration.StatsTestClient.GAME_READ_ONLY;
import static com.wilton.playground.integration.StatsTestClient.answer;
import static com.wilton.playground.integration.StatsTestClient.assertViolations;
import static com.wilton.playground.integration.StatsTestClient.expecting;
import static com.wilton.playground.integration.StatsTestClient.gameNotFound;
import static com.wilton.playground.integration.StatsTestClient.incremented;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;
import static com.wilton.playground.integration.StatsTestClient.violation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.wilton.playground.common.exception.InputViolation;
import com.wilton.playground.common.shared.ViolationCode;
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

        assertThat(owner.tester()
                        .document("query { %s(input: { gameIds: [%s] }, first: 10) { edges { node { %s } } } }"
                                .formatted(mutation.queryField(), gameId, String.join(" ", values.keySet())))
                        .execute()
                        .path(mutation.queryField() + ".edges[0].node")
                        .entity(MAP)
                        .get())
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
    void duplicateOrAbsentPlayer_isAViolationOfThatRow_andNothingIsSaved(
            StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-rows-owner");
        Account stranger = account("ssi-rows-stranger");
        String gameId = loggedGame(owner, sport);
        String ownRow = row(owner.id(), values);

        assertViolations(
                save(owner.tester(), mutation, gameId, "id", ownRow, ownRow),
                mutation,
                violation(DUPLICATE, "stats", "1"));
        assertViolations(
                save(owner.tester(), mutation, gameId, "id", ownRow, row(stranger.id(), values)),
                mutation,
                violation(NOT_PART_OF_TARGET, "stats", "1"));

        assertThat(saved(owner, mutation, gameId, "version", values)).containsEntry("version", 0);
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void gameOfAnotherSport_andPlayersNotInIt_areReportedTogether(StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-sport-owner");
        Account stranger = account("ssi-sport-stranger");
        String gameId = loggedGame(owner, sport.equals(BASKETBALL) ? VOLLEYBALL : BASKETBALL);

        assertViolations(
                save(owner.tester(), mutation, gameId, "id", row(owner.id(), values)),
                mutation,
                violation(WRONG_SPORT, "gameId"));
        assertViolations(
                save(owner.tester(), mutation, gameId, "id", row(stranger.id(), values), row(owner.id(), values)),
                mutation,
                violation(WRONG_SPORT, "gameId"),
                violation(NOT_PART_OF_TARGET, "stats", "0"));
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void saverWithoutTheRight_isNotAllowed(StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-role-owner");
        Account stranger = account("ssi-role-stranger");
        String gameId = startedPublicGame(owner, sport);

        assertThat(answer(save(stranger.tester(), mutation, gameId, "id", row(owner.id(), values)), mutation))
                .isEqualTo(GAME_NOT_ALLOWED);
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void gameOfAnArchivedLeagueOrGroup_isReadOnly(StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-archived-owner");
        String ofLeague = startedPublicGame(owner, sport);
        String ofGroup = startedPublicGame(owner, sport);
        moveToArchivedLeague(owner, ofLeague);
        moveToArchivedGroup(owner, ofGroup);

        for (String gameId : List.of(ofLeague, ofGroup)) {
            assertThat(answer(save(owner.tester(), mutation, gameId, "id", row(owner.id(), values)), mutation))
                    .isEqualTo(GAME_READ_ONLY);
        }
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void hiddenAndAbsentGame_areAnsweredAlike(StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-hidden-owner");
        Account stranger = account("ssi-hidden-stranger");
        String gameId = loggedGame(owner, sport);

        assertThat(answer(save(stranger.tester(), mutation, gameId, "id", row(owner.id(), values)), mutation))
                .isEqualTo(gameNotFound(gameId));
        assertThat(answer(save(stranger.tester(), mutation, "999999999", "id", row(owner.id(), values)), mutation))
                .isEqualTo(gameNotFound("999999999"));
    }

    @Test
    void moreThan200Rows_areRefused() {
        Account owner = account("ssi-cap-owner");
        String gameId = loggedGame(owner, BASKETBALL);
        String[] rows = LongStream.rangeClosed(1, 201)
                .mapToObj(id -> row(id, "assists: 1"))
                .toArray(String[]::new);

        assertViolations(
                save(owner.tester(), StatsMutation.BASKETBALL, gameId, "id", rows),
                StatsMutation.BASKETBALL,
                InputViolation.atMost(List.of("stats"), TOO_MANY, 200));
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void noRows_areRefused_evenForAGameThatDoesNotExist(StatsMutation mutation) {
        Account caller = account("ssi-empty-caller");

        assertViolations(
                save(caller.tester(), mutation, "999999999", "id"),
                mutation,
                InputViolation.atLeast(List.of("stats"), TOO_FEW, 1));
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

        static Stream<Arguments> oneBrokenRulePerCode() {
            return Stream.of(
                    arguments(
                            StatsMutation.BASKETBALL,
                            BASKETBALL,
                            "twoPointersMade: 4, twoPointersAttempted: 3",
                            broken("twoPointersMade", MADE_EXCEEDS_ATTEMPTED, 3)),
                    arguments(
                            StatsMutation.TENNIS,
                            TENNIS_SINGLES,
                            "breakPointsConverted: 5, breakPointOpportunities: 2",
                            broken("breakPointsConverted", MADE_EXCEEDS_ATTEMPTED, 2)),
                    arguments(
                            StatsMutation.FOOTBALL_SPECIAL_TEAMS,
                            FOOTBALL,
                            "extraPointsMade: 2, extraPointsAttempted: 1",
                            broken("extraPointsMade", MADE_EXCEEDS_ATTEMPTED, 1)),
                    arguments(
                            StatsMutation.VOLLEYBALL,
                            VOLLEYBALL,
                            "kills: 3, attackErrors: 3, attackAttempts: 5",
                            broken("kills", ATTACKS_EXCEED_ATTEMPTS, 5)),
                    arguments(
                            StatsMutation.BASEBALL_BATTING,
                            BASEBALL,
                            "hits: 3, atBats: 2",
                            broken("hits", HITS_EXCEED_AT_BATS, 2)),
                    arguments(
                            StatsMutation.BASEBALL_BATTING,
                            BASEBALL,
                            "homeRuns: 3, hits: 2",
                            broken("homeRuns", EXTRA_BASE_HITS_EXCEED_HITS, 2)),
                    arguments(
                            StatsMutation.BASEBALL_PITCHING,
                            BASEBALL,
                            "earnedRuns: 3, runsAllowed: 2",
                            broken("earnedRuns", EARNED_RUNS_EXCEED_RUNS, 2)),
                    arguments(
                            StatsMutation.BASEBALL_PITCHING,
                            BASEBALL,
                            "win: true, loss: true",
                            violation(MORE_THAN_ONE_DECISION, "stats", "0", "set", "win")),
                    arguments(
                            StatsMutation.BASEBALL_PITCHING,
                            BASEBALL,
                            "inningsPitched: 6.5",
                            violation(INVALID_FORMAT, "stats", "0", "set", "inningsPitched")),
                    arguments(
                            StatsMutation.FOOTBALL_OFFENSIVE,
                            FOOTBALL,
                            "fumblesLost: 2, fumbles: 1",
                            broken("fumblesLost", FUMBLES_LOST_EXCEED_FUMBLES, 1)),
                    arguments(
                            StatsMutation.FOOTBALL_OFFENSIVE,
                            FOOTBALL,
                            "receptions: 2, targets: 1",
                            broken("receptions", RECEPTIONS_EXCEED_TARGETS, 1)),
                    arguments(
                            StatsMutation.FOOTBALL_OFFENSIVE,
                            FOOTBALL,
                            "rushingYards: -100",
                            InputViolation.between(
                                    List.of("stats", "0", "set", "rushingYards"), OUT_OF_RANGE, -99, 999)));
        }

        @ParameterizedTest
        @MethodSource("oneBrokenRulePerCode")
        void brokenRule_isNamedWithItsPathCodeAndLimit_andNothingIsSaved(
                StatsMutation mutation, String sport, String values, InputViolation expected) {
            Account owner = account("ssi-rule-owner");
            String gameId = loggedGame(owner, sport);

            assertViolations(save(owner.tester(), mutation, gameId, "id", row(owner.id(), values)), mutation, expected);

            assertThat(saved(owner, mutation, gameId, "version", validValueOf(mutation)))
                    .containsEntry("version", 0);
        }

        @ParameterizedTest
        @MethodSource("com.wilton.playground.integration.StatsSaveIntegrationTest#everyMutation")
        void valuesOutOfRange_areRefusedInEveryCategory(StatsMutation mutation, String sport, String values) {
            Account owner = account("ssi-range-owner");
            String gameId = loggedGame(owner, sport);
            String field = values.substring(0, values.indexOf(':'));

            for (String outside : List.of("-1", "1000")) {
                assertViolations(
                        save(owner.tester(), mutation, gameId, "id", row(owner.id(), field + ": " + outside)),
                        mutation,
                        InputViolation.between(List.of("stats", "0", "set", field), OUT_OF_RANGE, 0, 999));
            }
        }

        @Test
        void everyProblemOfEveryRow_isReportedTogether_andNoRowIsSaved() {
            Account owner = account("ssi-all-owner");
            Account friend = account("ssi-all-friend");
            Account stranger = account("ssi-all-stranger");
            makeMutualFollows(owner.tester(), owner.id(), friend.tester(), friend.id());
            String gameId =
                    loggedPublic(owner, BASKETBALL, named("Reds", me(), player(friend)), named("Blues", guest("Ann")));

            assertViolations(
                    save(
                            owner.tester(),
                            StatsMutation.BASKETBALL,
                            gameId,
                            "id",
                            "{ userId: %s, set: { assists: 1000, freeThrowsMade: 2, freeThrowsAttempted: 1 }, "
                                            .formatted(owner.id())
                                    + "increments: [{ field: STEALS, by: -1 }] }",
                            row(stranger.id(), "assists: 1"),
                            row(friend.id(), "assists: -1")),
                    StatsMutation.BASKETBALL,
                    InputViolation.between(List.of("stats", "0", "set", "assists"), OUT_OF_RANGE, 0, 999),
                    InputViolation.between(List.of("stats", "0", "increments", "0"), OUT_OF_RANGE, 0, 999),
                    broken("freeThrowsMade", MADE_EXCEEDS_ATTEMPTED, 1),
                    violation(NOT_PART_OF_TARGET, "stats", "1"),
                    InputViolation.between(List.of("stats", "2", "set", "assists"), OUT_OF_RANGE, 0, 999));

            assertThat(jdbcTemplate.queryForObject(
                            "select count(*) from basketball_stats where game_id = ?",
                            Long.class,
                            Long.valueOf(gameId)))
                    .isZero();
        }

        @Test
        void ruleBrokenAgainstAStoredValue_isNamedAtWhatWasSent() {
            Account owner = account("ssi-stored-owner");
            String gameId = loggedGame(owner, BASKETBALL);
            saved(owner, StatsMutation.BASKETBALL, gameId, "id", "freeThrowsMade: 4, freeThrowsAttempted: 4");

            assertViolations(
                    save(
                            owner.tester(),
                            StatsMutation.BASKETBALL,
                            gameId,
                            "id",
                            incremented(owner.id(), "FREE_THROWS_MADE", 1)),
                    StatsMutation.BASKETBALL,
                    InputViolation.atMost(List.of("stats", "0", "increments", "0"), MADE_EXCEEDS_ATTEMPTED, 4));
            assertViolations(
                    save(
                            owner.tester(),
                            StatsMutation.BASKETBALL,
                            gameId,
                            "id",
                            row(owner.id(), "freeThrowsAttempted: 3")),
                    StatsMutation.BASKETBALL,
                    InputViolation.atLeast(
                            List.of("stats", "0", "set", "freeThrowsAttempted"), MADE_EXCEEDS_ATTEMPTED, 4));
        }

        @ParameterizedTest
        @MethodSource("com.wilton.playground.integration.StatsSaveIntegrationTest#everyMutation")
        void changesThatContradictThemselves_areReportedTogether_evenForAGameThatDoesNotExist(
                StatsMutation mutation, String sport, String values) {
            Account caller = account("ssi-contradiction-caller");
            String field = values.substring(0, values.indexOf(':'));
            String enumField = field.replaceAll("([A-Z])", "_$1").toUpperCase();

            assertViolations(
                    save(
                            caller.tester(),
                            mutation,
                            "999999999",
                            "id",
                            "{ userId: 1, set: { %s }, increments: [{ field: %s, by: 1 }] }"
                                    .formatted(values, enumField),
                            "{ userId: 1, expect: { %s } }".formatted(values)),
                    mutation,
                    violation(CONFLICTING_CHANGE, "stats", "0", "increments", "0"),
                    violation(DUPLICATE, "stats", "1"),
                    violation(EXPECT_WITHOUT_SET, "stats", "1", "expect", field));
        }

        private static InputViolation broken(String field, ViolationCode code, int max) {
            return InputViolation.atMost(List.of("stats", "0", "set", field), code, max);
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
            return viewer.tester()
                    .document("""
                            query { tennisStats(input: { gameIds: [%s] }, first: 10) { edges { node { %s } } } }
                            """.formatted(gameId, BREAK_POINTS))
                    .execute()
                    .path("tennisStats.edges[0].node")
                    .entity(MAP)
                    .get();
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

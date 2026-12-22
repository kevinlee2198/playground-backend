package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.assertInputRefused;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.LongStream;
import java.util.stream.Stream;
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

    @ParameterizedTest
    @MethodSource("everyMutation")
    void duplicateOrAbsentPlayer_isInvalidInputOnThatRow_andNothingIsSaved(
            StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-rows-owner");
        Account stranger = account("ssi-rows-stranger");
        String gameId = loggedGame(owner, sport);
        String ownRow = row(owner.id(), values);

        GraphQlTester.Response twice = save(owner.tester(), mutation, gameId, "id", ownRow, ownRow);
        assertInputRefused(twice, mutation, "DUPLICATE_PLAYER", mutation.rows() + "[1].userId");
        twice.path(mutation.field() + ".message")
                .entity(String.class)
                .isEqualTo("This person is listed more than once.");
        assertInputRefused(
                save(owner.tester(), mutation, gameId, "id", ownRow, row(stranger.id(), values)),
                mutation,
                "PLAYER_NOT_IN_GAME",
                mutation.rows() + "[1].userId");

        assertThat(saved(owner, mutation, gameId, "version", values)).containsEntry("version", 0);
    }

    @Test
    void moreThan200Rows_areRefused() {
        Account owner = account("ssi-cap-owner");
        String gameId = loggedGame(owner, BASKETBALL);
        String[] rows = LongStream.rangeClosed(1, 201)
                .mapToObj(id -> row(id, "assists: 1"))
                .toArray(String[]::new);

        assertInputRefused(
                save(owner.tester(), StatsMutation.BASKETBALL, gameId, "id", rows),
                StatsMutation.BASKETBALL,
                "TOO_MANY_ROWS",
                "stats");
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void noRows_areRefused_evenForAGameThatDoesNotExist(StatsMutation mutation) {
        Account caller = account("ssi-empty-caller");

        assertInputRefused(save(caller.tester(), mutation, "999999999", "id"), mutation, "NO_ROWS", mutation.rows());
    }

    @ParameterizedTest
    @MethodSource("everyMutation")
    void singlePlayerSave_absentPlayer_isInvalidInputOnUserId(StatsMutation mutation, String sport, String values) {
        Account owner = account("ssi-single-owner");
        Account stranger = account("ssi-single-stranger");
        String gameId = loggedGame(owner, sport);

        Map<String, Object> answer = owner.tester()
                .document("""
                        mutation {
                          %s(input: { gameId: %s, userId: %s, %s }) {
                            ... on InvalidInputError { code field }
                          }
                        }
                        """.formatted(mutation.singlePlayerField(), gameId, stranger.id(), values))
                .execute()
                .path(mutation.singlePlayerField())
                .entity(MAP)
                .get();

        assertThat(answer).isEqualTo(Map.of("code", "PLAYER_NOT_IN_GAME", "field", "userId"));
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
        void wholeTeamSave_returnsAllFour_andSoDoesALaterRead() {
            Account owner = account("ssi-break-points-bulk");
            String gameId = loggedGame(owner, TENNIS_SINGLES);

            assertThat(saved(owner, StatsMutation.TENNIS, gameId, BREAK_POINTS, ALL_FOUR))
                    .isEqualTo(breakPoints(3, 8, 5, 6));
            assertThat(read(owner, gameId)).isEqualTo(breakPoints(3, 8, 5, 6));
        }

        @Test
        void singlePlayerSave_returnsAllFour_andSoDoesALaterRead() {
            Account owner = account("ssi-break-points-single");
            String gameId = loggedGame(owner, TENNIS_SINGLES);

            assertThat(savedAlone(owner, gameId, ALL_FOUR)).isEqualTo(breakPoints(3, 8, 5, 6));
            assertThat(read(owner, gameId)).isEqualTo(breakPoints(3, 8, 5, 6));
        }

        @Test
        void wholeTeamSave_omittedKeepsTheStoredValue_andNullClearsIt() {
            Account owner = account("ssi-break-points-bulk-patch");
            String gameId = loggedGame(owner, TENNIS_SINGLES);
            saved(owner, StatsMutation.TENNIS, gameId, "id", ALL_FOUR);

            saved(owner, StatsMutation.TENNIS, gameId, "id", "breakPointsConverted: 4, breakPointsFaced: 7");
            assertThat(read(owner, gameId)).isEqualTo(breakPoints(4, 8, 5, 7));

            saved(owner, StatsMutation.TENNIS, gameId, "id", "breakPointOpportunities: null, breakPointsSaved: null");
            assertThat(read(owner, gameId)).isEqualTo(breakPoints(4, null, null, 7));
        }

        @Test
        void singlePlayerSave_omittedKeepsTheStoredValue_andNullClearsIt() {
            Account owner = account("ssi-break-points-single-patch");
            String gameId = loggedGame(owner, TENNIS_SINGLES);
            savedAlone(owner, gameId, ALL_FOUR);

            savedAlone(owner, gameId, "breakPointsConverted: 4, breakPointsFaced: 7");
            assertThat(read(owner, gameId)).isEqualTo(breakPoints(4, 8, 5, 7));

            savedAlone(owner, gameId, "breakPointOpportunities: null, breakPointsSaved: null");
            assertThat(read(owner, gameId)).isEqualTo(breakPoints(4, null, null, 7));
        }

        @Test
        void moreConvertedThanOpportunities_isSaved() {
            Account owner = account("ssi-break-points-return");
            String gameId = loggedGame(owner, TENNIS_SINGLES);

            saved(owner, StatsMutation.TENNIS, gameId, "id", "breakPointsConverted: 5, breakPointOpportunities: 2");

            assertThat(read(owner, gameId)).isEqualTo(breakPoints(5, 2, null, null));
        }

        @Test
        void moreSavedThanFaced_isSaved() {
            Account owner = account("ssi-break-points-serve");
            String gameId = loggedGame(owner, TENNIS_SINGLES);

            saved(owner, StatsMutation.TENNIS, gameId, "id", "breakPointsSaved: 5, breakPointsFaced: 2");

            assertThat(read(owner, gameId)).isEqualTo(breakPoints(null, null, 5, 2));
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

        private static Map<String, Object> savedAlone(Account player, String gameId, String values) {
            return player.tester()
                    .document("""
                            mutation {
                              saveTennisStats(input: { gameId: %s, userId: %s, %s }) {
                                ... on SaveTennisStatsResponse { tennisStats { %s } }
                              }
                            }
                            """.formatted(gameId, player.id(), values, BREAK_POINTS))
                    .execute()
                    .path("saveTennisStats.tennisStats")
                    .entity(MAP)
                    .get();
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

    private static Map<String, Object> saved(
            Account player, StatsMutation mutation, String gameId, String selection, String values) {
        return save(player.tester(), mutation, gameId, selection, row(player.id(), values))
                .path(mutation.field() + "." + mutation.rows() + "[0]")
                .entity(MAP)
                .get();
    }
}

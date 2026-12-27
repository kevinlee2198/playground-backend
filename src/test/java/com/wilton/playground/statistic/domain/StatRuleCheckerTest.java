package com.wilton.playground.statistic.domain;

import static com.wilton.playground.statistic.domain.StatRule.madeOfAttempted;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.statistic.domain.StatRule.AtMostOne;
import com.wilton.playground.statistic.domain.StatRule.NotMore;
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import com.wilton.playground.statistic.domain.soccer.SoccerStats;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class StatRuleCheckerTest {

    private static final StatRule TWO_POINTERS = madeOfAttempted("twoPointersMade", "twoPointersAttempted");
    private static final StatRule FREE_THROWS = madeOfAttempted("freeThrowsMade", "freeThrowsAttempted");
    private static final StatRule ATTACKS = new NotMore(List.of("kills", "attackErrors"), "attackAttempts");
    private static final StatRule HITS = new NotMore(List.of("hits"), "atBats");
    private static final StatRule EXTRA_BASE_HITS = new NotMore(List.of("doubles", "triples", "homeRuns"), "hits");
    private static final StatRule ONE_DECISION = new AtMostOne(List.of("win", "loss", "creditedSave"));

    static Stream<Case<?>> cases() {
        return Stream.of(
                new Case<>(BasketballStats.SHEET, "twoPointersMade: 3, twoPointersAttempted: 3"),
                new Case<>(BasketballStats.SHEET, "twoPointersMade: 4, twoPointersAttempted: 3", TWO_POINTERS),
                new Case<>(
                        BasketballStats.SHEET,
                        "threePointersMade: 1, threePointersAttempted: 0",
                        madeOfAttempted("threePointersMade", "threePointersAttempted")),
                new Case<>(BasketballStats.SHEET, "freeThrowsMade: 2, freeThrowsAttempted: 1", FREE_THROWS),
                new Case<>(BasketballStats.SHEET, "twoPointersMade: 4"),
                new Case<>(BasketballStats.SHEET, "twoPointersAttempted: 4"),
                new Case<>(
                        BasketballStats.SHEET,
                        "twoPointersMade: 4, twoPointersAttempted: 3, freeThrowsMade: 2, freeThrowsAttempted: 1",
                        TWO_POINTERS,
                        FREE_THROWS),
                new Case<>(
                        TennisStats.SHEET,
                        "firstServesIn: 2, firstServeAttempts: 1",
                        madeOfAttempted("firstServesIn", "firstServeAttempts")),
                new Case<>(
                        TennisStats.SHEET,
                        "firstServePointsWon: 2, firstServePointsPlayed: 1",
                        madeOfAttempted("firstServePointsWon", "firstServePointsPlayed")),
                new Case<>(
                        TennisStats.SHEET,
                        "secondServePointsWon: 2, secondServePointsPlayed: 1",
                        madeOfAttempted("secondServePointsWon", "secondServePointsPlayed")),
                new Case<>(
                        TennisStats.SHEET,
                        "breakPointsConverted: 2, breakPointOpportunities: 1",
                        madeOfAttempted("breakPointsConverted", "breakPointOpportunities")),
                new Case<>(
                        TennisStats.SHEET,
                        "breakPointsSaved: 2, breakPointsFaced: 1",
                        madeOfAttempted("breakPointsSaved", "breakPointsFaced")),
                new Case<>(
                        TennisStats.SHEET,
                        "returnPointsWon: 2, returnPointsPlayed: 1",
                        madeOfAttempted("returnPointsWon", "returnPointsPlayed")),
                new Case<>(TennisStats.SHEET, "breakPointsConverted: 1, breakPointOpportunities: 1"),
                new Case<>(VolleyballStats.SHEET, "kills: 3, attackErrors: 2, attackAttempts: 5"),
                new Case<>(VolleyballStats.SHEET, "kills: 3, attackErrors: 3, attackAttempts: 5", ATTACKS),
                new Case<>(VolleyballStats.SHEET, "attackErrors: 1, attackAttempts: 0", ATTACKS),
                new Case<>(VolleyballStats.SHEET, "kills: 3, attackErrors: 3"),
                new Case<>(SoccerStats.SHEET, "goals: 5, shotsOnTarget: 2, shots: 2"),
                new Case<>(SoccerStats.SHEET, "shotsOnTarget: 3, shots: 2", madeOfAttempted("shotsOnTarget", "shots")),
                new Case<>(BaseballBattingStats.SHEET, "hits: 2, atBats: 2"),
                new Case<>(BaseballBattingStats.SHEET, "hits: 3, atBats: 2", HITS),
                new Case<>(BaseballBattingStats.SHEET, "doubles: 1, triples: 1, homeRuns: 1, hits: 3"),
                new Case<>(BaseballBattingStats.SHEET, "doubles: 1, triples: 1, homeRuns: 2, hits: 3", EXTRA_BASE_HITS),
                new Case<>(BaseballBattingStats.SHEET, "homeRuns: 1"),
                new Case<>(BaseballBattingStats.SHEET, "homeRuns: 4, hits: 3, atBats: 2", HITS, EXTRA_BASE_HITS),
                new Case<>(BaseballPitchingStats.SHEET, "earnedRuns: 2, runsAllowed: 2"),
                new Case<>(
                        BaseballPitchingStats.SHEET,
                        "earnedRuns: 3, runsAllowed: 2",
                        new NotMore(List.of("earnedRuns"), "runsAllowed")),
                new Case<>(BaseballPitchingStats.SHEET, "win: 1, loss: 0, creditedSave: 0"),
                new Case<>(BaseballPitchingStats.SHEET, "win: 1, loss: 1", ONE_DECISION),
                new Case<>(BaseballPitchingStats.SHEET, "loss: 1, creditedSave: 1", ONE_DECISION),
                new Case<>(BaseballPitchingStats.SHEET, "win: 1, creditedSave: 1", ONE_DECISION),
                new Case<>(BaseballFieldingStats.SHEET, "putouts: 1, assists: 9, errors: 5"),
                new Case<>(PickleballStats.SHEET, "aces: 5, pointsWon: 1"),
                new Case<>(
                        FootballOffensiveStats.SHEET,
                        "completions: 2, passAttempts: 1",
                        madeOfAttempted("completions", "passAttempts")),
                new Case<>(FootballOffensiveStats.SHEET, "fumblesLost: 1, fumbles: 1"),
                new Case<>(
                        FootballOffensiveStats.SHEET,
                        "fumblesLost: 2, fumbles: 1",
                        new NotMore(List.of("fumblesLost"), "fumbles")),
                new Case<>(FootballOffensiveStats.SHEET, "receptions: 1, targets: 1"),
                new Case<>(
                        FootballOffensiveStats.SHEET,
                        "receptions: 2, targets: 1",
                        new NotMore(List.of("receptions"), "targets")),
                new Case<>(FootballDefensiveStats.SHEET, "interceptions: 0, interceptionReturnTouchdowns: 1"),
                new Case<>(
                        FootballSpecialTeamsStats.SHEET,
                        "fieldGoalsMade: 2, fieldGoalsAttempted: 1",
                        madeOfAttempted("fieldGoalsMade", "fieldGoalsAttempted")),
                new Case<>(
                        FootballSpecialTeamsStats.SHEET,
                        "extraPointsMade: 2, extraPointsAttempted: 1",
                        madeOfAttempted("extraPointsMade", "extraPointsAttempted")));
    }

    @ParameterizedTest
    @MethodSource("cases")
    void namesEveryBrokenRule(Case<?> rowAndRules) {
        assertThat(rowAndRules.brokenRules()).containsExactlyInAnyOrderElementsOf(rowAndRules.broken());
    }

    @Test
    void totalsTooLargeForAnInt_areStillCompared() {
        assertThat(new Case<>(VolleyballStats.SHEET, "kills: 2147483647, attackErrors: 2147483647, attackAttempts: 5")
                        .brokenRules())
                .containsExactly(ATTACKS);
    }

    record Case<T>(StatSheet<T> sheet, String row, List<StatRule> broken) {

        Case(StatSheet<T> sheet, String row, StatRule... broken) {
            this(sheet, row, List.of(broken));
        }

        List<StatRule> brokenRules() {
            T statistics = sheet.newRow().get();
            for (String entry : row.split(", ")) {
                String[] nameAndValue = entry.split(": ");
                sheet.field(nameAndValue[0]).write(statistics, Integer.valueOf(nameAndValue[1]));
            }
            return StatRuleChecker.brokenRules(sheet, statistics);
        }

        @Override
        public String toString() {
            return sheet.newRow().get().getClass().getSimpleName() + " " + row + " -> " + broken;
        }
    }
}

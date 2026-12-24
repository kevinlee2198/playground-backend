package com.wilton.playground.statistic.domain;

import static com.wilton.playground.common.shared.ViolationCode.ATTACKS_EXCEED_ATTEMPTS;
import static com.wilton.playground.common.shared.ViolationCode.EARNED_RUNS_EXCEED_RUNS;
import static com.wilton.playground.common.shared.ViolationCode.EXTRA_BASE_HITS_EXCEED_HITS;
import static com.wilton.playground.common.shared.ViolationCode.FUMBLES_LOST_EXCEED_FUMBLES;
import static com.wilton.playground.common.shared.ViolationCode.HITS_EXCEED_AT_BATS;
import static com.wilton.playground.common.shared.ViolationCode.MADE_EXCEEDS_ATTEMPTED;
import static com.wilton.playground.common.shared.ViolationCode.MORE_THAN_ONE_DECISION;
import static com.wilton.playground.common.shared.ViolationCode.RECEPTIONS_EXCEED_TARGETS;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.ViolationCode;
import com.wilton.playground.statistic.domain.StatRuleChecker.BrokenRule;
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
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class StatRuleCheckerTest {

    static Stream<Case<?>> cases() {
        return Stream.of(
                new Case<>(BasketballStats.SHEET, "twoPointersMade: 3, twoPointersAttempted: 3"),
                new Case<>(
                        BasketballStats.SHEET, "twoPointersMade: 4, twoPointersAttempted: 3", MADE_EXCEEDS_ATTEMPTED),
                new Case<>(
                        BasketballStats.SHEET,
                        "threePointersMade: 1, threePointersAttempted: 0",
                        MADE_EXCEEDS_ATTEMPTED),
                new Case<>(BasketballStats.SHEET, "freeThrowsMade: 2, freeThrowsAttempted: 1", MADE_EXCEEDS_ATTEMPTED),
                new Case<>(BasketballStats.SHEET, "twoPointersMade: 4"),
                new Case<>(BasketballStats.SHEET, "twoPointersAttempted: 4"),
                new Case<>(
                        BasketballStats.SHEET,
                        "twoPointersMade: 4, twoPointersAttempted: 3, freeThrowsMade: 2, freeThrowsAttempted: 1",
                        MADE_EXCEEDS_ATTEMPTED,
                        MADE_EXCEEDS_ATTEMPTED),
                new Case<>(TennisStats.SHEET, "firstServesIn: 2, firstServeAttempts: 1", MADE_EXCEEDS_ATTEMPTED),
                new Case<>(
                        TennisStats.SHEET, "firstServePointsWon: 2, firstServePointsPlayed: 1", MADE_EXCEEDS_ATTEMPTED),
                new Case<>(
                        TennisStats.SHEET,
                        "secondServePointsWon: 2, secondServePointsPlayed: 1",
                        MADE_EXCEEDS_ATTEMPTED),
                new Case<>(
                        TennisStats.SHEET,
                        "breakPointsConverted: 2, breakPointOpportunities: 1",
                        MADE_EXCEEDS_ATTEMPTED),
                new Case<>(TennisStats.SHEET, "breakPointsSaved: 2, breakPointsFaced: 1", MADE_EXCEEDS_ATTEMPTED),
                new Case<>(TennisStats.SHEET, "returnPointsWon: 2, returnPointsPlayed: 1", MADE_EXCEEDS_ATTEMPTED),
                new Case<>(TennisStats.SHEET, "breakPointsConverted: 1, breakPointOpportunities: 1"),
                new Case<>(VolleyballStats.SHEET, "kills: 3, attackErrors: 2, attackAttempts: 5"),
                new Case<>(
                        VolleyballStats.SHEET, "kills: 3, attackErrors: 3, attackAttempts: 5", ATTACKS_EXCEED_ATTEMPTS),
                new Case<>(VolleyballStats.SHEET, "attackErrors: 1, attackAttempts: 0", ATTACKS_EXCEED_ATTEMPTS),
                new Case<>(VolleyballStats.SHEET, "kills: 3, attackErrors: 3"),
                new Case<>(BaseballBattingStats.SHEET, "hits: 2, atBats: 2"),
                new Case<>(BaseballBattingStats.SHEET, "hits: 3, atBats: 2", HITS_EXCEED_AT_BATS),
                new Case<>(BaseballBattingStats.SHEET, "doubles: 1, triples: 1, homeRuns: 1, hits: 3"),
                new Case<>(
                        BaseballBattingStats.SHEET,
                        "doubles: 1, triples: 1, homeRuns: 2, hits: 3",
                        EXTRA_BASE_HITS_EXCEED_HITS),
                new Case<>(BaseballBattingStats.SHEET, "homeRuns: 1"),
                new Case<>(
                        BaseballBattingStats.SHEET,
                        "homeRuns: 4, hits: 3, atBats: 2",
                        HITS_EXCEED_AT_BATS,
                        EXTRA_BASE_HITS_EXCEED_HITS),
                new Case<>(BaseballPitchingStats.SHEET, "earnedRuns: 2, runsAllowed: 2"),
                new Case<>(BaseballPitchingStats.SHEET, "earnedRuns: 3, runsAllowed: 2", EARNED_RUNS_EXCEED_RUNS),
                new Case<>(BaseballPitchingStats.SHEET, "win: 1, loss: 0, creditedSave: 0"),
                new Case<>(BaseballPitchingStats.SHEET, "win: 1, loss: 1", MORE_THAN_ONE_DECISION),
                new Case<>(BaseballPitchingStats.SHEET, "loss: 1, creditedSave: 1", MORE_THAN_ONE_DECISION),
                new Case<>(BaseballPitchingStats.SHEET, "win: 1, creditedSave: 1", MORE_THAN_ONE_DECISION),
                new Case<>(BaseballFieldingStats.SHEET, "putouts: 1, assists: 9, errors: 5"),
                new Case<>(PickleballStats.SHEET, "aces: 5, pointsWon: 1"),
                new Case<>(FootballOffensiveStats.SHEET, "completions: 2, passAttempts: 1", MADE_EXCEEDS_ATTEMPTED),
                new Case<>(FootballOffensiveStats.SHEET, "fumblesLost: 1, fumbles: 1"),
                new Case<>(FootballOffensiveStats.SHEET, "fumblesLost: 2, fumbles: 1", FUMBLES_LOST_EXCEED_FUMBLES),
                new Case<>(FootballOffensiveStats.SHEET, "receptions: 1, targets: 1"),
                new Case<>(FootballOffensiveStats.SHEET, "receptions: 2, targets: 1", RECEPTIONS_EXCEED_TARGETS),
                new Case<>(FootballDefensiveStats.SHEET, "interceptions: 0, interceptionReturnTouchdowns: 1"),
                new Case<>(
                        FootballSpecialTeamsStats.SHEET,
                        "fieldGoalsMade: 2, fieldGoalsAttempted: 1",
                        MADE_EXCEEDS_ATTEMPTED),
                new Case<>(
                        FootballSpecialTeamsStats.SHEET,
                        "extraPointsMade: 2, extraPointsAttempted: 1",
                        MADE_EXCEEDS_ATTEMPTED));
    }

    @ParameterizedTest
    @MethodSource("cases")
    void namesEveryBrokenRule(Case<?> rowAndRules) {
        assertThat(rowAndRules.brokenRules())
                .extracting(broken -> broken.rule().code())
                .containsExactlyInAnyOrderElementsOf(rowAndRules.broken());
    }

    @Test
    void aBrokenRule_carriesTheTotalOfItsPartsAndTheLimit() {
        assertThat(new Case<>(BaseballBattingStats.SHEET, "doubles: 2, homeRuns: 3, hits: 4").brokenRules())
                .singleElement()
                .satisfies(broken -> {
                    assertThat(broken.total()).isEqualTo(5);
                    assertThat(broken.limit()).isEqualTo(4);
                });
    }

    @Test
    void totalsTooLargeForAnInt_areStillCompared() {
        assertThat(new Case<>(VolleyballStats.SHEET, "kills: 2147483647, attackErrors: 2147483647, attackAttempts: 5")
                        .brokenRules())
                .hasSize(1);
    }

    record Case<T>(StatSheet<T> sheet, String row, List<ViolationCode> broken) {

        Case(StatSheet<T> sheet, String row, ViolationCode... broken) {
            this(sheet, row, List.of(broken));
        }

        List<BrokenRule> brokenRules() {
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

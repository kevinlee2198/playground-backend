package com.wilton.playground.statistic.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.exception.InputViolation;
import com.wilton.playground.common.shared.ViolationCode;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.StatSheet;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import com.wilton.playground.statistic.service.dto.RefusedStatChange;
import com.wilton.playground.statistic.service.dto.StatIncrement;
import com.wilton.playground.statistic.service.dto.StatsChange;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StatRowEditTest {

    private static final long USER_ID = 10L;

    private final VolleyballStats volleyball = new VolleyballStats();
    private final BaseballPitchingStats pitching = new BaseballPitchingStats();

    @Test
    void set_writesWhatWasSent_andLeavesTheRest() {
        volleyball.setKills(5);
        volleyball.setAces(2);

        assertThat(apply(set(Map.of("kills", 7)))).isEmpty();

        assertThat(volleyball.getKills()).isEqualTo(7);
        assertThat(volleyball.getAces()).isEqualTo(2);
    }

    @Test
    void set_withNull_clears() {
        volleyball.setKills(5);

        apply(set(Collections.singletonMap("kills", null)));

        assertThat(volleyball.getKills()).isNull();
    }

    @Test
    void increments_addToTheCurrentValue_andCountAnEmptyOneAsZero() {
        volleyball.setKills(5);

        apply(increments(new StatIncrement("kills", 2), new StatIncrement("kills", -1), new StatIncrement("aces", 1)));

        assertThat(volleyball.getKills()).isEqualTo(6);
        assertThat(volleyball.getAces()).isEqualTo(1);
    }

    @Test
    void theDerivedValues_followTheChange() {
        volleyball.setAces(2);

        apply(set(Map.of("kills", 7)));

        assertThat(volleyball.getPoints()).isEqualTo(9);
    }

    @Test
    void expect_thatHolds_letsTheFieldBeSet() {
        volleyball.setKills(5);

        assertThat(apply(expecting(Map.of("kills", 7), Map.of("kills", 5)))).isEmpty();

        assertThat(volleyball.getKills()).isEqualTo(7);
    }

    @Test
    void expect_ofAnEmptyField_holdsOnlyWhileItIsEmpty() {
        Map<String, Object> empty = Collections.singletonMap("aces", null);

        assertThat(apply(expecting(Map.of("aces", 3), empty))).isEmpty();
        assertThat(apply(expecting(Map.of("aces", 4), empty))).containsExactly(new RefusedStatChange(USER_ID, "aces"));

        assertThat(volleyball.getAces()).isEqualTo(3);
    }

    @Test
    void expect_thatNoLongerHolds_refusesThatFieldOnly() {
        volleyball.setKills(6);
        volleyball.setAces(2);

        assertThat(apply(expecting(Map.of("kills", 7, "aces", 3), Map.of("kills", 5, "aces", 2))))
                .containsExactly(new RefusedStatChange(USER_ID, "kills"));

        assertThat(volleyball.getKills()).isEqualTo(6);
        assertThat(volleyball.getAces()).isEqualTo(3);
    }

    @Test
    void innings_areSetComparedAndAddedInThirds() {
        pitching.setInningsPitchedThirds(19);

        assertThat(applyPitching(expecting(Map.of("inningsPitched", 6.2), Map.of("inningsPitched", 6.1))))
                .isEmpty();
        assertThat(pitching.getInningsPitchedThirds()).isEqualTo(20);

        applyPitching(increments(new StatIncrement("inningsPitched", 2)));
        assertThat(pitching.getInningsPitchedThirds()).isEqualTo(22);
    }

    @Test
    void anExpectedInningsValueThatCannotExist_neverHolds() {
        pitching.setInningsPitchedThirds(19);

        assertThat(applyPitching(expecting(Map.of("inningsPitched", 7.0), Map.of("inningsPitched", 6.5))))
                .containsExactly(new RefusedStatChange(USER_ID, "inningsPitched"));
    }

    @Test
    void valueOutOfItsRange_isNamedWithBothLimits() {
        assertThat(violations(set(Map.of("kills", -1))))
                .containsExactly(outOfRange(List.of("stats", "3", "set", "kills"), 0, 999));
        assertThat(StatRowEdit.apply(
                                FootballOffensiveStats.SHEET,
                                new FootballOffensiveStats(),
                                set(Map.of("passingYards", -100)),
                                0)
                        .violations())
                .containsExactly(outOfRange(List.of("stats", "0", "set", "passingYards"), -99, 999));
        assertThat(violationsOfPitching(set(Map.of("inningsPitched", 999.1))))
                .containsExactly(outOfRange(List.of("stats", "3", "set", "inningsPitched"), 0, 999));
    }

    @Test
    void inningsThatEndInAnythingElseThanTenthsOfOuts_areAnInvalidFormat() {
        assertThat(violationsOfPitching(set(Map.of("inningsPitched", 6.3))))
                .containsExactly(new InputViolation(
                        List.of("stats", "3", "set", "inningsPitched"), ViolationCode.INVALID_FORMAT));
    }

    @Test
    void incrementsThatLeaveTheRange_areNamedOnce_atTheLastOneOfThatField() {
        volleyball.setKills(998);

        assertThat(violations(increments(
                        new StatIncrement("kills", 1), new StatIncrement("aces", 1), new StatIncrement("kills", 1))))
                .containsExactly(outOfRange(List.of("stats", "3", "increments", "2"), 0, 999));
    }

    @Test
    void incrementsThatPassOutsideTheRangeAndComeBack_areFine() {
        assertThat(violations(increments(new StatIncrement("kills", -1), new StatIncrement("kills", 2))))
                .isEmpty();
        assertThat(volleyball.getKills()).isEqualTo(1);
    }

    @Test
    void incrementsTooLargeToAddUp_areOutOfRange() {
        assertThat(violations(increments(
                        new StatIncrement("kills", Integer.MAX_VALUE), new StatIncrement("kills", Integer.MAX_VALUE))))
                .containsExactly(outOfRange(List.of("stats", "3", "increments", "1"), 0, 999));
    }

    @Test
    void brokenRule_isNamedAtTheFirstPartThatWasSent_withTheLimit() {
        volleyball.setKills(3);
        volleyball.setAttackAttempts(4);

        assertThat(violations(set(Map.of("attackErrors", 2))))
                .containsExactly(InputViolation.atMost(
                        List.of("stats", "3", "set", "attackErrors"), ViolationCode.ATTACKS_EXCEED_ATTEMPTS, 4));
    }

    @Test
    void brokenRule_isNamedAtTheIncrementOfItsPart() {
        volleyball.setKills(3);
        volleyball.setAttackAttempts(4);

        assertThat(violations(increments(new StatIncrement("aces", 1), new StatIncrement("kills", 2))))
                .containsExactly(InputViolation.atMost(
                        List.of("stats", "3", "increments", "1"), ViolationCode.ATTACKS_EXCEED_ATTEMPTS, 4));
    }

    @Test
    void brokenRule_ofWhichOnlyTheLimitWasSent_isNamedThere_withTheTotalOfItsParts() {
        volleyball.setKills(3);
        volleyball.setAttackErrors(2);

        assertThat(violations(set(Map.of("attackAttempts", 4))))
                .containsExactly(InputViolation.atLeast(
                        List.of("stats", "3", "set", "attackAttempts"), ViolationCode.ATTACKS_EXCEED_ATTEMPTS, 5));
    }

    @Test
    void brokenRule_isNotNamedAtAPartThatWasRefused() {
        volleyball.setKills(3);

        assertThat(violations(expecting(Map.of("kills", 1, "attackAttempts", 2), Map.of("kills", 0))))
                .containsExactly(InputViolation.atLeast(
                        List.of("stats", "3", "set", "attackAttempts"), ViolationCode.ATTACKS_EXCEED_ATTEMPTS, 3));
    }

    @Test
    void refusedLimit_isComparedAsItIsStored_soTheRowBreaksTheRule() {
        volleyball.setKills(4);
        volleyball.setAttackAttempts(5);

        StatRowEdit<VolleyballStats> edit = StatRowEdit.apply(
                VolleyballStats.SHEET,
                volleyball,
                expecting(Map.of("kills", 6, "attackAttempts", 6), Map.of("kills", 4, "attackAttempts", 3)),
                3);

        assertThat(edit.refused()).containsExactly(new RefusedStatChange(USER_ID, "attackAttempts"));
        assertThat(edit.violations())
                .containsExactly(InputViolation.atMost(
                        List.of("stats", "3", "set", "kills"), ViolationCode.ATTACKS_EXCEED_ATTEMPTS, 5));
    }

    @Test
    void limitThatIsItselfOutOfRange_breaksNoRuleAsWell() {
        volleyball.setKills(3);

        assertThat(violations(set(Map.of("attackAttempts", -1))))
                .containsExactly(outOfRange(List.of("stats", "3", "set", "attackAttempts"), 0, 999));
    }

    @Test
    void secondDecision_isNamedAtTheFlagThatWasSet_withoutALimit() {
        pitching.setLoss(true);

        assertThat(violationsOfPitching(set(Map.of("win", false, "creditedSave", true))))
                .containsExactly(new InputViolation(
                        List.of("stats", "3", "set", "creditedSave"), ViolationCode.MORE_THAN_ONE_DECISION));
    }

    @Test
    void everyProblemOfTheRow_isNamed() {
        volleyball.setAttackAttempts(4);

        assertThat(violations(new StatsChange(
                        USER_ID, Map.of("kills", 1000, "aces", -1), List.of(new StatIncrement("digs", -1)), Map.of())))
                .containsExactlyInAnyOrder(
                        outOfRange(List.of("stats", "3", "set", "kills"), 0, 999),
                        outOfRange(List.of("stats", "3", "set", "aces"), 0, 999),
                        outOfRange(List.of("stats", "3", "increments", "0"), 0, 999),
                        InputViolation.atMost(
                                List.of("stats", "3", "set", "kills"), ViolationCode.ATTACKS_EXCEED_ATTEMPTS, 4));
    }

    private static InputViolation outOfRange(List<String> path, int min, int max) {
        return InputViolation.between(path, ViolationCode.OUT_OF_RANGE, min, max);
    }

    private List<InputViolation> violations(StatsChange change) {
        return StatRowEdit.apply(VolleyballStats.SHEET, volleyball, change, 3).violations();
    }

    private List<InputViolation> violationsOfPitching(StatsChange change) {
        return StatRowEdit.apply(BaseballPitchingStats.SHEET, pitching, change, 3)
                .violations();
    }

    private List<RefusedStatChange> apply(StatsChange change) {
        return apply(VolleyballStats.SHEET, volleyball, change);
    }

    private List<RefusedStatChange> applyPitching(StatsChange change) {
        return apply(BaseballPitchingStats.SHEET, pitching, change);
    }

    private static <T extends AbstractStatistic> List<RefusedStatChange> apply(
            StatSheet<T> sheet, T row, StatsChange change) {
        StatRowEdit<T> edit = StatRowEdit.apply(sheet, row, change, 0);
        assertThat(edit.violations()).isEmpty();
        return edit.refused();
    }

    private static StatsChange set(Map<String, Object> values) {
        return new StatsChange(USER_ID, values, List.of(), Map.of());
    }

    private static StatsChange expecting(Map<String, Object> values, Map<String, Object> expected) {
        return new StatsChange(USER_ID, values, List.of(), expected);
    }

    private static StatsChange increments(StatIncrement... increments) {
        return new StatsChange(USER_ID, Map.of(), List.of(increments), Map.of());
    }
}

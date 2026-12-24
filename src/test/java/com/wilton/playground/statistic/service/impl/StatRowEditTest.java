package com.wilton.playground.statistic.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.StatSheet;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import com.wilton.playground.statistic.exception.StatsNotAcceptedException;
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
    private final FootballOffensiveStats football = new FootballOffensiveStats();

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
    void valueOutOfItsRange_isNotAccepted() {
        assertNotAccepted(VolleyballStats.SHEET, volleyball, set(Map.of("kills", -1)));
        assertNotAccepted(VolleyballStats.SHEET, volleyball, set(Map.of("kills", 1000)));
        assertNotAccepted(FootballOffensiveStats.SHEET, football, set(Map.of("passingYards", -100)));
        assertNotAccepted(BaseballPitchingStats.SHEET, pitching, set(Map.of("inningsPitched", 999.1)));
    }

    @Test
    void valueAtTheEndOfItsRange_isAccepted() {
        assertThat(apply(set(Map.of("kills", 999)))).isEmpty();
        assertThat(apply(FootballOffensiveStats.SHEET, football, set(Map.of("passingYards", -99))))
                .isEmpty();
        assertThat(applyPitching(set(Map.of("inningsPitched", 999.0)))).isEmpty();
    }

    @Test
    void inningsThatEndInAnythingElseThanTenthsOfOuts_areNotAccepted() {
        assertNotAccepted(BaseballPitchingStats.SHEET, pitching, set(Map.of("inningsPitched", 6.3)));
    }

    @Test
    void incrementsThatLeaveTheRange_areNotAccepted() {
        volleyball.setKills(998);

        assertNotAccepted(
                VolleyballStats.SHEET,
                volleyball,
                increments(new StatIncrement("kills", 1), new StatIncrement("aces", 1), new StatIncrement("kills", 1)));
    }

    @Test
    void incrementsThatPassOutsideTheRangeAndComeBack_areFine() {
        assertThat(apply(increments(new StatIncrement("kills", -1), new StatIncrement("kills", 2))))
                .isEmpty();
        assertThat(volleyball.getKills()).isEqualTo(1);
    }

    @Test
    void incrementsTooLargeToAddUp_areNotAccepted() {
        assertNotAccepted(
                VolleyballStats.SHEET,
                volleyball,
                increments(
                        new StatIncrement("kills", Integer.MAX_VALUE),
                        new StatIncrement("kills", Integer.MAX_VALUE),
                        new StatIncrement("kills", 2)));
    }

    @Test
    void ruleBrokenByAPartThatIsSet_isNotAccepted() {
        volleyball.setKills(3);
        volleyball.setAttackAttempts(4);

        assertNotAccepted(VolleyballStats.SHEET, volleyball, set(Map.of("attackErrors", 2)));
    }

    @Test
    void ruleBrokenByAnIncrement_isNotAccepted() {
        volleyball.setKills(3);
        volleyball.setAttackAttempts(4);

        assertNotAccepted(VolleyballStats.SHEET, volleyball, increments(new StatIncrement("kills", 2)));
    }

    @Test
    void ruleBrokenByItsLimitOnly_isNotAccepted() {
        volleyball.setKills(3);
        volleyball.setAttackErrors(2);

        assertNotAccepted(VolleyballStats.SHEET, volleyball, set(Map.of("attackAttempts", 4)));
    }

    @Test
    void refusedPart_isComparedAsItIsStored_soTheRowBreaksTheRule() {
        volleyball.setKills(3);

        assertNotAccepted(
                VolleyballStats.SHEET,
                volleyball,
                expecting(Map.of("kills", 1, "attackAttempts", 2), Map.of("kills", 0)));
    }

    @Test
    void refusedLimit_isComparedAsItIsStored_soTheRowBreaksTheRule() {
        volleyball.setKills(4);
        volleyball.setAttackAttempts(5);

        assertNotAccepted(
                VolleyballStats.SHEET,
                volleyball,
                expecting(Map.of("kills", 6, "attackAttempts", 6), Map.of("kills", 4, "attackAttempts", 3)));
    }

    @Test
    void secondDecision_isNotAccepted() {
        pitching.setLoss(true);

        assertNotAccepted(BaseballPitchingStats.SHEET, pitching, set(Map.of("win", false, "creditedSave", true)));
    }

    private static <T extends AbstractStatistic> void assertNotAccepted(StatSheet<T> sheet, T row, StatsChange change) {
        assertThatExceptionOfType(StatsNotAcceptedException.class).isThrownBy(() -> apply(sheet, row, change));
    }

    private List<RefusedStatChange> apply(StatsChange change) {
        return apply(VolleyballStats.SHEET, volleyball, change);
    }

    private List<RefusedStatChange> applyPitching(StatsChange change) {
        return apply(BaseballPitchingStats.SHEET, pitching, change);
    }

    private static <T extends AbstractStatistic> List<RefusedStatChange> apply(
            StatSheet<T> sheet, T row, StatsChange change) {
        return StatRowEdit.apply(sheet, row, change);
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

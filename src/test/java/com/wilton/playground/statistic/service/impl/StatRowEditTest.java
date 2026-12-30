package com.wilton.playground.statistic.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.StatSheet;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import com.wilton.playground.statistic.service.dto.StatIncrement;
import com.wilton.playground.statistic.service.dto.StatsChange;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StatRowEditTest {

    private static final long ATHLETE_ID = 10L;

    private final VolleyballStats volleyball = new VolleyballStats();
    private final BaseballPitchingStats pitching = new BaseballPitchingStats();
    private final FootballOffensiveStats football = new FootballOffensiveStats();

    @Test
    void set_writesWhatWasSent_andLeavesTheRest() {
        volleyball.setKills(5);
        volleyball.setAces(2);

        apply(set(Map.of("kills", 7)));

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
    void innings_areSetAndAddedInThirds() {
        applyPitching(set(Map.of("inningsPitched", 6.2)));
        assertThat(pitching.getInningsPitchedThirds()).isEqualTo(20);

        applyPitching(increments(new StatIncrement("inningsPitched", 2)));
        assertThat(pitching.getInningsPitchedThirds()).isEqualTo(22);
    }

    @Test
    void valueOutOfItsRange_isNotAccepted() {
        assertNotAccepted(set(Map.of("kills", -1)));
        assertNotAccepted(set(Map.of("kills", 1000)));
        assertNotAccepted(FootballOffensiveStats.SHEET, football, set(Map.of("passingYards", -100)));
        assertNotAccepted(BaseballPitchingStats.SHEET, pitching, set(Map.of("inningsPitched", 999.1)));
    }

    @Test
    void valueAtTheEndOfItsRange_isAccepted() {
        apply(set(Map.of("kills", 999)));
        StatRowEdit.apply(FootballOffensiveStats.SHEET, football, set(Map.of("passingYards", -99)));
        applyPitching(set(Map.of("inningsPitched", 999.0)));

        assertThat(volleyball.getKills()).isEqualTo(999);
        assertThat(football.getPassingYards()).isEqualTo(-99);
        assertThat(pitching.getInningsPitchedThirds()).isEqualTo(2997);
    }

    @Test
    void inningsThatEndInAnythingElseThanTenthsOfOuts_areNotAccepted() {
        assertNotAccepted(BaseballPitchingStats.SHEET, pitching, set(Map.of("inningsPitched", 6.3)));
    }

    @Test
    void incrementsThatLeaveTheRange_areNotAccepted() {
        volleyball.setKills(998);

        assertNotAccepted(
                increments(new StatIncrement("kills", 1), new StatIncrement("aces", 1), new StatIncrement("kills", 1)));
        assertNotAccepted(increments(new StatIncrement("blocks", -1)));
    }

    @Test
    void incrementsThatPassOutsideTheRangeAndComeBack_areFine() {
        apply(increments(new StatIncrement("kills", -1), new StatIncrement("kills", 2)));

        assertThat(volleyball.getKills()).isEqualTo(1);
    }

    @Test
    void incrementsTooLargeToAddUp_areNotAccepted() {
        assertNotAccepted(increments(
                new StatIncrement("kills", Integer.MAX_VALUE),
                new StatIncrement("kills", Integer.MAX_VALUE),
                new StatIncrement("kills", 2)));
    }

    @Test
    void ruleBrokenByAPartThatIsSet_isNotAccepted() {
        volleyball.setKills(3);
        volleyball.setAttackAttempts(4);

        assertNotAccepted(set(Map.of("attackErrors", 2)));
    }

    @Test
    void ruleBrokenByAnIncrement_isNotAccepted() {
        volleyball.setKills(3);
        volleyball.setAttackAttempts(4);

        assertNotAccepted(increments(new StatIncrement("kills", 2)));
    }

    @Test
    void ruleBrokenByItsLimitOnly_isNotAccepted() {
        volleyball.setKills(3);
        volleyball.setAttackErrors(2);

        assertNotAccepted(set(Map.of("attackAttempts", 4)));
    }

    @Test
    void secondDecision_isNotAccepted() {
        pitching.setLoss(true);

        assertNotAccepted(BaseballPitchingStats.SHEET, pitching, set(Map.of("win", false, "creditedSave", true)));
    }

    private void assertNotAccepted(StatsChange change) {
        assertNotAccepted(VolleyballStats.SHEET, volleyball, change);
    }

    private static <T extends AbstractStatistic> void assertNotAccepted(StatSheet<T> sheet, T row, StatsChange change) {
        assertThatExceptionOfType(InvalidRequestException.class)
                .isThrownBy(() -> StatRowEdit.apply(sheet, row, change));
    }

    private void apply(StatsChange change) {
        StatRowEdit.apply(VolleyballStats.SHEET, volleyball, change);
    }

    private void applyPitching(StatsChange change) {
        StatRowEdit.apply(BaseballPitchingStats.SHEET, pitching, change);
    }

    private static StatsChange set(Map<String, Object> values) {
        return new StatsChange(ATHLETE_ID, values, List.of());
    }

    private static StatsChange increments(StatIncrement... increments) {
        return new StatsChange(ATHLETE_ID, Map.of(), List.of(increments));
    }
}

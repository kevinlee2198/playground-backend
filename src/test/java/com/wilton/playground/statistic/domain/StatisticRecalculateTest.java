package com.wilton.playground.statistic.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.domain.basketball.GenericShotGroup;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

class StatisticRecalculateTest {

    @Nested
    class Basketball {

        @Test
        void changedShots_changeEveryValueDerivedFromThem() {
            BasketballStats stats = statsWithShots();
            stats.recalculate();

            stats.getTwoPointers().setMade(4);
            stats.getThreePointers().setAttempted(8);
            stats.getFreeThrows().setMade(1);
            stats.recalculate();

            assertThat(stats.getTwoPointers().getPercentage()).isEqualTo(0.5f);
            assertThat(stats.getThreePointers().getPercentage()).isEqualTo(0.25f);
            assertThat(stats.getFreeThrows().getPercentage()).isEqualTo(0.25f);
            assertThat(stats.getFieldGoals().getMade()).isEqualTo(6);
            assertThat(stats.getFieldGoals().getAttempted()).isEqualTo(16);
            assertThat(stats.getFieldGoals().getPercentage()).isEqualTo(0.375f);
            assertThat(stats.getPoints()).isEqualTo(15);
        }

        @Test
        void clearedShots_clearEveryValueDerivedFromThem() {
            BasketballStats stats = statsWithShots();
            stats.recalculate();

            Stream.of(stats.getTwoPointers(), stats.getThreePointers(), stats.getFreeThrows())
                    .forEach(shots -> {
                        shots.setMade(null);
                        shots.setAttempted(null);
                    });
            stats.recalculate();

            assertThat(stats.getPoints()).isNull();
            assertThat(Stream.of(
                            stats.getTwoPointers(),
                            stats.getThreePointers(),
                            stats.getFreeThrows(),
                            stats.getFieldGoals()))
                    .allSatisfy(shots -> {
                        assertThat(shots.getMade()).isNull();
                        assertThat(shots.getAttempted()).isNull();
                        assertThat(shots.getPercentage()).isNull();
                    });
        }

        @ParameterizedTest
        @CsvSource({
            "5,  , 1, 4, 6,  ,",
            "3,  , 1, 4, 4,  ,",
            "1,  , 1, 10, 2,  ,",
            "3,  ,  ,  , 3,  ,",
            " , 5,  ,  ,  , 5,",
            " , 5, 2, 4,  , 9,",
            "2, 4, 1,  , 3,  ,",
            "2, 4,  , 3,  , 7,",
            "0, 5,  ,  , 0, 5, 0",
            " ,  , 1, 4, 1, 4, 0.25",
        })
        void fieldGoals_areMissingWhereAPartWasNotEntered(
                Integer twoPointersMade,
                Integer twoPointersAttempted,
                Integer threePointersMade,
                Integer threePointersAttempted,
                Integer made,
                Integer attempted,
                Float percentage) {
            BasketballStats stats = new BasketballStats();
            stats.setTwoPointers(new GenericShotGroup(twoPointersMade, twoPointersAttempted));
            stats.setThreePointers(new GenericShotGroup(threePointersMade, threePointersAttempted));
            stats.recalculate();

            assertThat(stats.getFieldGoals().getPercentage()).isEqualTo(percentage);
            assertThat(stats.getFieldGoals().getMade()).isEqualTo(made);
            assertThat(stats.getFieldGoals().getAttempted()).isEqualTo(attempted);
        }

        static Stream<Arguments> shotGroups() {
            return Stream.of(
                    arguments(shotGroup("two-pointers", BasketballStats::getTwoPointers), 6),
                    arguments(shotGroup("three-pointers", BasketballStats::getThreePointers), 9),
                    arguments(shotGroup("free throws", BasketballStats::getFreeThrows), 3));
        }

        private static Named<Function<BasketballStats, GenericShotGroup>> shotGroup(
                String name, Function<BasketballStats, GenericShotGroup> shotGroup) {
            return Named.of(name, shotGroup);
        }

        @ParameterizedTest
        @MethodSource("shotGroups")
        void shotsEnteredOnARowWithoutShotGroups_areKept(
                Function<BasketballStats, GenericShotGroup> shotGroup, int points) {
            BasketballStats stats = new BasketballStats();
            stats.setTwoPointers(null);
            stats.setThreePointers(null);
            stats.setFreeThrows(null);

            shotGroup.apply(stats).setMade(3);
            stats.recalculate();

            assertThat(shotGroup.apply(stats).getMade()).isEqualTo(3);
            assertThat(stats.getPoints()).isEqualTo(points);
        }

        @Test
        void rebounds_areTheSumOfWhatIsEntered() {
            BasketballStats stats = new BasketballStats();
            stats.setOffensiveRebounds(2);
            stats.setDefensiveRebounds(5);
            stats.recalculate();
            assertThat(stats.getTotalRebounds()).isEqualTo(7);

            stats.setOffensiveRebounds(null);
            stats.recalculate();
            assertThat(stats.getTotalRebounds()).isEqualTo(5);

            stats.setDefensiveRebounds(null);
            stats.recalculate();
            assertThat(stats.getTotalRebounds()).isNull();
        }

        private BasketballStats statsWithShots() {
            BasketballStats stats = new BasketballStats();
            stats.setTwoPointers(new GenericShotGroup(2, 8));
            stats.setThreePointers(new GenericShotGroup(2, 4));
            stats.setFreeThrows(new GenericShotGroup(3, 4));
            return stats;
        }
    }

    @Test
    void volleyball_pointsFollowKillsAcesAndBlocks() {
        VolleyballStats stats = new VolleyballStats();
        stats.setKills(3);
        stats.setAces(2);
        stats.setBlocks(1);
        stats.recalculate();
        assertThat(stats.getPoints()).isEqualTo(6);

        stats.setKills(null);
        stats.recalculate();
        assertThat(stats.getPoints()).isEqualTo(3);

        stats.setAces(null);
        stats.setBlocks(null);
        stats.recalculate();
        assertThat(stats.getPoints()).isNull();

        stats.setKills(0);
        stats.recalculate();
        assertThat(stats.getPoints()).isZero();
    }

    @Test
    void baseballBatting_averageFollowsHitsAndAtBats() {
        BaseballBattingStats stats = new BaseballBattingStats();
        stats.setHits(1);
        stats.setAtBats(4);
        stats.recalculate();
        assertThat(stats.getBattingAverage()).isEqualTo(0.25f);

        stats.setHits(2);
        stats.recalculate();
        assertThat(stats.getBattingAverage()).isEqualTo(0.5f);

        stats.setAtBats(0);
        stats.recalculate();
        assertThat(stats.getBattingAverage()).isNull();
    }

    @Test
    void baseballPitching_eraFollowsEarnedRunsAndInnings() {
        BaseballPitchingStats stats = new BaseballPitchingStats();
        stats.setEarnedRuns(2);
        stats.setInningsPitchedThirds(27);
        stats.recalculate();
        assertThat(stats.getEra()).isEqualTo(2f);

        stats.setEarnedRuns(4);
        stats.recalculate();
        assertThat(stats.getEra()).isEqualTo(4f);

        stats.setInningsPitchedThirds(null);
        stats.recalculate();
        assertThat(stats.getEra()).isNull();
    }

    @Test
    void baseballFielding_percentageFollowsPutoutsAssistsAndErrors() {
        BaseballFieldingStats stats = new BaseballFieldingStats();
        stats.setPutouts(2);
        stats.setAssists(1);
        stats.setErrors(1);
        stats.recalculate();
        assertThat(stats.getFieldingPercentage()).isEqualTo(0.75f);

        stats.setErrors(3);
        stats.recalculate();
        assertThat(stats.getFieldingPercentage()).isEqualTo(0.5f);

        stats.setErrors(null);
        stats.recalculate();
        assertThat(stats.getFieldingPercentage()).isNull();
    }

    @ParameterizedTest
    @EnumSource
    void everyCategory_keepsWhatWasEntered(StatCategory category) {
        assertKeepsWhatWasEntered(StatSheets.of(category));
    }

    private static <T extends AbstractStatistic> void assertKeepsWhatWasEntered(StatSheet<T> sheet) {
        T statistic = sheet.newRow().get();
        int value = 1;
        for (StatField<T> field : sheet.fields()) {
            field.write(statistic, value++);
        }
        List<Integer> entered = valuesOf(sheet, statistic);

        statistic.recalculate();

        assertThat(valuesOf(sheet, statistic)).isEqualTo(entered);
    }

    private static <T> List<Integer> valuesOf(StatSheet<T> sheet, T statistic) {
        return sheet.fields().stream().map(field -> field.read(statistic)).toList();
    }
}

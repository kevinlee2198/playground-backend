package com.wilton.playground.statistic.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.domain.basketball.GenericShotGroup;
import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import java.time.Instant;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.PropertyAccessorFactory;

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

    static Stream<Named<Supplier<AbstractStatistic>>> statisticsWithoutDerivedValues() {
        return Stream.of(
                Named.of("pickleball", PickleballStats::new),
                Named.of("tennis", TennisStats::new),
                Named.of("football offensive", FootballOffensiveStats::new),
                Named.of("football defensive", FootballDefensiveStats::new),
                Named.of("football special teams", FootballSpecialTeamsStats::new));
    }

    @ParameterizedTest
    @MethodSource("statisticsWithoutDerivedValues")
    void statisticWithoutDerivedValues_keepsWhatWasEntered(Supplier<AbstractStatistic> newStatistic) {
        AbstractStatistic entered = withEveryNumberSet(newStatistic.get());
        AbstractStatistic recalculated = withEveryNumberSet(newStatistic.get());

        recalculated.recalculate();

        assertThat(recalculated)
                .usingRecursiveComparison()
                .ignoringFieldsOfTypes(Instant.class)
                .isEqualTo(entered);
    }

    private static AbstractStatistic withEveryNumberSet(AbstractStatistic statistic) {
        BeanWrapper properties = PropertyAccessorFactory.forBeanPropertyAccess(statistic);
        int value = 1;
        for (var property : BeanUtils.getPropertyDescriptors(statistic.getClass())) {
            if (property.getWriteMethod() != null && property.getPropertyType() == Integer.class) {
                properties.setPropertyValue(property.getName(), value++);
            }
        }
        return statistic;
    }
}

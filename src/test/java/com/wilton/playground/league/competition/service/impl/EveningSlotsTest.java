package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.competition.service.impl.EveningSlots.Slot;
import com.wilton.playground.league.competition.service.impl.RoundRobin.Pair;
import java.time.LocalTime;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class EveningSlotsTest {

    private static final int UNEVENNESS_REACHED = 3;

    @ParameterizedTest
    @CsvSource({"12, 3, 2", "12, 4, 3", "7, 3, 1", "40, 5, 4", "2, 1, 1"})
    void everyGameGetsASlotOfItsOwn_andTheSameInputTheSameOnes(int teams, int startTimes, int courts) {
        List<List<Pair>> games = RoundRobin.pairsByEvening(teamIds(teams), 20);
        List<Slot> slots = slots(startTimes, courts);

        List<List<Slot>> given = EveningSlots.slotOfEachGame(games, slots);

        assertThat(given).hasSameSizeAs(games);
        for (int evening = 0; evening < games.size(); evening++) {
            assertThat(given.get(evening))
                    .hasSameSizeAs(games.get(evening))
                    .doesNotHaveDuplicates()
                    .isSubsetOf(slots);
        }
        assertThat(EveningSlots.slotOfEachGame(games, slots)).isEqualTo(given);
    }

    @Test
    void withFewerSlotsThanGames_noGameGetsOne() {
        List<List<Pair>> games = RoundRobin.pairsByEvening(teamIds(12), 11);

        assertThat(EveningSlots.slotOfEachGame(games, slots(5, 1))).isEmpty();
        assertThat(EveningSlots.slotOfEachGame(games, slots(6, 1))).hasSize(11);
    }

    @Test
    void theStartTimesAreSharedAmongTheTeams() {
        List<List<Pair>> games = RoundRobin.pairsByEvening(teamIds(12), 11);
        List<Slot> slots = slots(3, 2);

        List<List<Slot>> given = EveningSlots.slotOfEachGame(games, slots);

        assertThat(given).hasSize(11);
        assertThat(teamIds(12))
                .allSatisfy(team ->
                        assertThat(unevenness(team, games, given, slots)).isLessThanOrEqualTo(UNEVENNESS_REACHED));
    }

    private static int unevenness(Long team, List<List<Pair>> games, List<List<Slot>> given, List<Slot> slots) {
        List<LocalTime> played = IntStream.range(0, games.size())
                .boxed()
                .flatMap(evening -> IntStream.range(0, games.get(evening).size())
                        .filter(game -> plays(team, games.get(evening).get(game)))
                        .mapToObj(game -> given.get(evening).get(game).startTime()))
                .toList();
        List<Integer> counts = slots.stream()
                .map(Slot::startTime)
                .distinct()
                .map(startTime -> Collections.frequency(played, startTime))
                .toList();
        return Collections.max(counts) - Collections.min(counts);
    }

    private static boolean plays(Long team, Pair pair) {
        return pair.homeTeamId().equals(team) || pair.awayTeamId().equals(team);
    }

    private static List<Slot> slots(int startTimes, int courts) {
        return IntStream.range(0, startTimes)
                .mapToObj(LocalTime.of(18, 0)::plusHours)
                .flatMap(startTime -> Stream.iterate(1, court -> court + 1)
                        .limit(courts)
                        .map(court -> new Slot(startTime, "" + court)))
                .toList();
    }

    private static List<Long> teamIds(int teams) {
        return LongStream.rangeClosed(1, teams).boxed().toList();
    }
}

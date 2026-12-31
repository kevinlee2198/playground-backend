package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.competition.service.impl.RoundRobin.Pair;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class RoundRobinTest {

    static LongStream numbersOfTeams() {
        return LongStream.rangeClosed(2, 40);
    }

    @ParameterizedTest
    @MethodSource("numbersOfTeams")
    void inAFullRound_eachPairMeetsOnce_andNobodyPlaysTwiceAnEvening(long teams) {
        List<List<Pair>> round = fullRound(teams);

        assertThat(round.stream().flatMap(List::stream).map(RoundRobinTest::teamsOf))
                .doesNotHaveDuplicates()
                .allSatisfy(pair -> assertThat(pair).hasSize(2))
                .hasSize((int) (teams * (teams - 1) / 2));
        assertThat(round)
                .allSatisfy(evening -> assertThat(evening.stream().flatMap(RoundRobinTest::homeAndAway))
                        .doesNotHaveDuplicates()
                        .hasSize((int) (teams - teams % 2)));
    }

    @ParameterizedTest
    @MethodSource("numbersOfTeams")
    void inAFullRound_homeGamesDifferByAtMostOne(long teams) {
        Map<Long, Integer> homeGames = new HashMap<>();
        teamIds(teams).forEach(team -> homeGames.put(team, 0));
        fullRound(teams).stream()
                .flatMap(List::stream)
                .forEach(pair -> homeGames.merge(pair.homeTeamId(), 1, Integer::sum));

        Collection<Integer> counts = homeGames.values();
        assertThat(Collections.max(counts) - Collections.min(counts)).isLessThanOrEqualTo(1);
    }

    @ParameterizedTest
    @MethodSource("numbersOfTeams")
    void inAFullRound_homeAndAwayAlternate_asFarAsTheNumberOfTeamsAllows(long teams) {
        List<List<Pair>> round = fullRound(teams);

        long twiceInARow = teamIds(teams).stream()
                .mapToLong(team -> {
                    List<Boolean> atHome = round.stream()
                            .flatMap(List::stream)
                            .filter(pair -> teamsOf(pair).contains(team))
                            .map(pair -> pair.homeTeamId().equals(team))
                            .toList();
                    return IntStream.range(1, atHome.size())
                            .filter(game -> atHome.get(game).equals(atHome.get(game - 1)))
                            .count();
                })
                .sum();

        assertThat(twiceInARow).isEqualTo(teams % 2 == 0 ? teams - 2 : 0);
    }

    @Test
    void anOddNumberOfTeams_leavesEachTeamFreeOnce() {
        List<Long> free = fullRound(7).stream()
                .flatMap(evening -> teamIds(7).stream()
                        .filter(team -> evening.stream()
                                .flatMap(RoundRobinTest::homeAndAway)
                                .noneMatch(team::equals)))
                .toList();

        assertThat(free).containsExactlyInAnyOrderElementsOf(teamIds(7));
    }

    @Test
    void afterAFullRound_theSamePairsMeetWithHomeAndAwayExchanged_andThenAsAtFirst() {
        List<List<Pair>> evenings = RoundRobin.pairsByEvening(teamIds(6), 12);

        List<List<Pair>> first = evenings.subList(0, 5);
        assertThat(evenings.subList(5, 10))
                .isEqualTo(first.stream()
                        .map(evening -> evening.stream()
                                .map(pair -> new Pair(pair.awayTeamId(), pair.homeTeamId()))
                                .toList())
                        .toList());
        assertThat(evenings.subList(10, 12)).isEqualTo(first.subList(0, 2));
    }

    private static List<List<Pair>> fullRound(long teams) {
        int evenings = (int) (teams - 1 + teams % 2);
        List<List<Pair>> round = RoundRobin.pairsByEvening(teamIds(teams), evenings);
        assertThat(round).hasSize(evenings);
        return round;
    }

    private static List<Long> teamIds(long teams) {
        return LongStream.rangeClosed(1, teams).boxed().toList();
    }

    private static Set<Long> teamsOf(Pair pair) {
        return Set.of(pair.homeTeamId(), pair.awayTeamId());
    }

    private static Stream<Long> homeAndAway(Pair pair) {
        return Stream.of(pair.homeTeamId(), pair.awayTeamId());
    }
}

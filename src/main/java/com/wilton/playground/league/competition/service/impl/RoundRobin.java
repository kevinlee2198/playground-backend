package com.wilton.playground.league.competition.service.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

final class RoundRobin {

    private RoundRobin() {}

    record Pair(Long homeTeamId, Long awayTeamId) {

        private Pair exchanged() {
            return new Pair(awayTeamId, homeTeamId);
        }
    }

    static List<List<Pair>> pairsByEvening(List<Long> teamIds, int evenings) {
        int eveningsInARound = teamIds.size() % 2 == 0 ? teamIds.size() - 1 : teamIds.size();
        return IntStream.range(0, evenings)
                .mapToObj(evening -> {
                    List<Pair> pairs = pairsOfEvening(teamIds, evening % eveningsInARound);
                    boolean everySecondRound = evening / eveningsInARound % 2 == 1;
                    return everySecondRound
                            ? pairs.stream().map(Pair::exchanged).toList()
                            : pairs;
                })
                .toList();
    }

    private static List<Pair> pairsOfEvening(List<Long> teamIds, int evening) {
        List<Pair> pairs = new ArrayList<>();
        List<Long> circle = teamIds;
        if (teamIds.size() % 2 == 0) {
            circle = teamIds.subList(0, teamIds.size() - 1);
            Pair withTheLastTeam = new Pair(teamIds.get(evening), teamIds.getLast());
            pairs.add(evening % 2 == 0 ? withTheLastTeam : withTheLastTeam.exchanged());
        }
        for (int distance = 1; distance <= circle.size() / 2; distance++) {
            Long after = circle.get((evening + distance) % circle.size());
            Long before = circle.get(Math.floorMod(evening - distance, circle.size()));
            pairs.add(distance % 2 == 0 ? new Pair(before, after) : new Pair(after, before));
        }
        return pairs;
    }
}

package com.wilton.playground.league.competition.service.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

final class RoundRobin {

    private RoundRobin() {}

    record Pair(Long homeTeamId, Long awayTeamId) {}

    static List<List<Pair>> pairsByEvening(List<Long> teamIds, int evenings) {
        int eveningsInARound = teamIds.size() - 1 + teamIds.size() % 2;
        return IntStream.range(0, evenings)
                .mapToObj(evening -> pairs(
                        teamIds, eveningsInARound, evening % eveningsInARound, evening / eveningsInARound % 2 == 1))
                .toList();
    }

    private static List<Pair> pairs(List<Long> teamIds, int circle, int middle, boolean exchanged) {
        List<Pair> pairs = new ArrayList<>();
        if (teamIds.size() > circle) {
            pairs.add(pair(teamIds.get(middle), teamIds.get(circle), exchanged != (middle % 2 == 1)));
        }
        for (int distance = 1; distance <= circle / 2; distance++) {
            Long after = teamIds.get((middle + distance) % circle);
            Long before = teamIds.get((middle - distance + circle) % circle);
            pairs.add(pair(after, before, exchanged != (distance % 2 == 0)));
        }
        return pairs;
    }

    private static Pair pair(Long home, Long away, boolean exchanged) {
        return exchanged ? new Pair(away, home) : new Pair(home, away);
    }
}

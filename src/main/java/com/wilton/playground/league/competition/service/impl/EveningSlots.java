package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.league.competition.service.impl.RoundRobin.Pair;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class EveningSlots {

    private EveningSlots() {}

    record Slot(LocalTime startTime, String court) {}

    private record TeamAtTime(Long teamId, LocalTime startTime) {}

    static List<List<Slot>> slotOfEachGame(List<List<Pair>> gamesByEvening, List<Slot> slots) {
        if (gamesByEvening.stream().anyMatch(games -> games.size() > slots.size())) {
            return List.of();
        }
        Map<TeamAtTime, Integer> timesPlayed = new HashMap<>();
        List<List<Slot>> slotsByEvening = new ArrayList<>();
        for (List<Pair> games : gamesByEvening) {
            List<Slot> free = new ArrayList<>(slots);
            List<Slot> given = new ArrayList<>();
            for (Pair game : games) {
                Slot slot = Collections.min(
                        free,
                        Comparator.comparingInt(
                                candidate -> timesPlayedByBoth(timesPlayed, game, candidate.startTime())));
                free.remove(slot);
                given.add(slot);
                timesPlayed.merge(new TeamAtTime(game.homeTeamId(), slot.startTime()), 1, Integer::sum);
                timesPlayed.merge(new TeamAtTime(game.awayTeamId(), slot.startTime()), 1, Integer::sum);
            }
            slotsByEvening.add(given);
        }
        return slotsByEvening;
    }

    private static int timesPlayedByBoth(Map<TeamAtTime, Integer> timesPlayed, Pair game, LocalTime startTime) {
        return timesPlayed.getOrDefault(new TeamAtTime(game.homeTeamId(), startTime), 0)
                + timesPlayed.getOrDefault(new TeamAtTime(game.awayTeamId(), startTime), 0);
    }
}

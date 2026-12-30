package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.domain.GameAthlete;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What one viewer gets of the answers to a game. {@code waiting}, {@code cannot} and the counts of those who did not
 * answer or can't come are null for a viewer who may not know them.
 *
 * @param groupId the game's group, or null
 * @param cannotBySideId an entry for each side of a team of the viewer's, also when the whole game's answers are not
 *     for them
 * @param placeUserIds the accounts with a place in the game, whatever they answered. Not for the viewer.
 */
public record AnswersOfGame(
        Long gameId,
        Long groupId,
        AnswerCount count,
        Map<Long, AnswerCount> countBySideId,
        Map<Long, List<GameAthlete>> cannotBySideId,
        int waitingCount,
        List<GameAthlete> withoutSide,
        List<GameAthlete> waiting,
        List<GameAthlete> cannot,
        Set<Long> placeUserIds) {

    public AnswerCount countOf(Long sideId) {
        return countBySideId.getOrDefault(
                sideId, new AnswerCount(0, count.notAnswered() == null ? null : 0, count.cannot() == null ? null : 0));
    }

    public List<GameAthlete> cannotOn(Long sideId) {
        return cannot == null
                ? cannotBySideId.get(sideId)
                : cannot.stream().filter(athlete -> athlete.isOn(sideId)).toList();
    }
}

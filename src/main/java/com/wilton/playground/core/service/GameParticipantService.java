package com.wilton.playground.core.service;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.CreateSideRequest;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface GameParticipantService {
    Map<Long, Boolean> areUsersInGame(Set<Long> userIds, Long gameId, PlaygroundPrincipal principal);

    GameSide createSide(LockedGame locked, CreateSideRequest request, PlaygroundPrincipal principal);

    GameSide addAthlete(LockedGame locked, AddAthleteRequest request, PlaygroundPrincipal principal);

    /**
     * Takes these athletes off the game, all of them or none. In a singles game the side goes with its athlete; only
     * someone who leaves a recorded game by themselves leaves the side and its score behind. For a caller who may take
     * others off, a place that is not in this game already counts as removed, whether it is gone or in another game.
     *
     * @throws ResourceNotFoundException if the game does not exist
     */
    void removeAthletes(Long gameId, Set<Long> athleteIds, PlaygroundPrincipal principal);

    /**
     * Removes a side of any kind, with its athletes and its score.
     *
     * @return the id of its game
     * @throws ResourceNotFoundException if the side does not exist
     */
    Long removeSide(Long id, PlaygroundPrincipal principal);

    /** The sides of each game that has any, by side number. */
    Map<Long, List<GameSide>> getSidesByGameIds(Set<Long> gameIds);

    /** Each with its game. */
    List<GameSide> getSidesByIds(Set<Long> ids);

    /** The athletes of each side that has any, with their persons, in the order they were placed. */
    Map<Long, List<GameAthlete>> getAthletesBySideId(Set<Long> sideIds);

    Map<Long, List<Long>> getSelfRemovedUserIds(Collection<Long> gameIds, PlaygroundPrincipal principal);
}

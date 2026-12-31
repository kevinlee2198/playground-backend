package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.AddSideRequest;
import com.wilton.playground.user.domain.Person;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface GameSideService {
    /** Only those who play and are on a side, each with its person. */
    List<GameAthlete> getAthletesOfGame(Long gameId);

    GameSide addSide(LockedGame locked, AddSideRequest request, PlaygroundPrincipal principal);

    /** Precondition: the member is the person that the request's memberId stands for, null without one. */
    GameSide addAthlete(LockedGame locked, AddAthleteRequest request, Person member, PlaygroundPrincipal principal);

    GameSide putIn(LockedGame locked, GameAthlete athlete, PlaygroundPrincipal principal);

    GameSide moveAthlete(Long athleteId, Long sideId, String token, PlaygroundPrincipal principal);

    void removeAthletes(Long gameId, Set<Long> athleteIds, PlaygroundPrincipal principal);

    Long removeSide(Long id, PlaygroundPrincipal principal);

    Map<Long, List<GameSide>> getSidesByGameIds(Set<Long> gameIds);

    /** Each with its game. */
    List<GameSide> getSidesByIds(Set<Long> ids);

    Map<Long, List<GameAthlete>> getAthletesBySideId(Set<Long> sideIds);

    Map<Long, List<Long>> getSelfRemovedUserIds(Collection<Long> gameIds, PlaygroundPrincipal principal);
}

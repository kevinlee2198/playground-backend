package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface GameParticipantService {
    Map<Long, Boolean> areUsersInGame(Set<Long> userIds, Long gameId, PlaygroundPrincipal principal);

    GameSide createIndividualParticipant(LockedGame locked, Long userId, PlaygroundPrincipal principal);

    GameSide addGuestToTeamInstance(Long teamInstanceId, String displayName, PlaygroundPrincipal principal);

    Map<Long, List<Person>> getGuestsBySideId(Set<Long> sideIds);

    GameSide createTeamInstance(LockedGame locked, CreateTeamInstanceRequest request, PlaygroundPrincipal principal);

    GameSide addAthlete(LockedGame locked, AddAthleteRequest request, PlaygroundPrincipal principal);

    /**
     * Takes these athletes off the game, all of them or none. In a singles game the side goes with its athlete; only
     * someone who leaves a recorded game by themselves leaves the side and its score behind. For a caller who may take
     * others off, a place that is gone already counts as removed.
     *
     * @throws ResourceNotFoundException if the game does not exist, or one of the places is in another game
     */
    void removeAthletes(Long gameId, Set<Long> athleteIds, PlaygroundPrincipal principal);

    /**
     * Removes a side of any kind, with its athletes and its score.
     *
     * @return the id of its game
     * @throws ResourceNotFoundException if the side does not exist
     */
    Long removeSide(Long id, PlaygroundPrincipal principal);

    Optional<GameSide> deleteIndividualParticipant(Long id, PlaygroundPrincipal principal);

    Optional<GameSide> deleteTeamInstance(Long id, PlaygroundPrincipal principal);

    Window<GameSide> getSidesByGameId(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);

    /** The sides of each game that has any, by side number. */
    Map<Long, List<GameSide>> getSidesByGameIds(Set<Long> gameIds);

    /** Each with its game. */
    List<GameSide> getSidesByIds(Set<Long> ids);

    /** The athletes of each side that has any, with their persons, in the order they were placed. */
    Map<Long, List<GameAthlete>> getAthletesBySideId(Set<Long> sideIds);

    Map<Long, List<PlaygroundUser>> getRosterBySideId(Set<Long> sideIds, PlaygroundPrincipal principal);

    GameSide addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    /**
     * Remove a user from a team instance. Removing a user not on the team is a no-op.
     *
     * @param teamInstanceId the team instance to remove the user from
     * @param userId the user to remove
     * @param principal the authenticated user
     * @return the updated team instance
     * @throws ResourceNotFoundException if the team instance does not exist
     */
    GameSide removeUserFromTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    GameSide removeHiddenUserFromTeamInstance(Long teamInstanceId, String hiddenUserId, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    GameSide removeUsersFromTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    Map<Long, List<Long>> getSelfRemovedUserIds(Collection<Long> gameIds, PlaygroundPrincipal principal);
}

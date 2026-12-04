package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.GuestParticipant;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface GameParticipantService {
    Optional<TeamInstance> getTeamInstance(Long id, PlaygroundPrincipal principal);

    TeamInstance getTeamInstanceStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException;

    IndividualParticipant getIndividualParticipantStrict(Long id, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    boolean isUserInGame(Long userId, Long gameId, PlaygroundPrincipal principal);

    Map<Long, Boolean> areUsersInGame(Set<Long> userIds, Long gameId, PlaygroundPrincipal principal);

    IndividualParticipant createIndividualParticipant(
            CreateIndividualParticipantRequest request, PlaygroundPrincipal principal);

    /**
     * Adds a named, account-less guest to an INDIVIDUAL-participation game. Guests are added by
     * game managers, so this is authorized as {@code update} on the game (not the self-join
     * {@code individual-participant.create} rules).
     */
    IndividualParticipant createGuestParticipant(Long gameId, String displayName, PlaygroundPrincipal principal);

    /**
     * As {@link #createGuestParticipant(Long, String, PlaygroundPrincipal)} but attributing the guest
     * to {@code addedByUserId} rather than the caller — for system-driven adds on behalf of a member
     * (e.g. a waitlist promotion), since the system principal is not a user row.
     */
    IndividualParticipant createGuestParticipant(
            Long gameId, String displayName, Long addedByUserId, PlaygroundPrincipal principal);

    TeamInstance addGuestToTeamInstance(Long teamInstanceId, String displayName, PlaygroundPrincipal principal);

    Map<Long, List<GuestParticipant>> getGuestsInTeamInstances(Set<Long> teamInstanceIds);

    List<GuestParticipant> getGuestParticipants(Set<Long> guestParticipantIds);

    TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal);

    List<TeamInstance> createTeamInstances(List<CreateTeamInstanceRequest> requests, PlaygroundPrincipal principal);

    TeamInstance updateTeamInstance(UpdateTeamInstanceRequest request, PlaygroundPrincipal principal);

    List<TeamInstance> updateTeamInstances(List<UpdateTeamInstanceRequest> request, PlaygroundPrincipal principal);

    IndividualParticipant updateIndividualParticipant(
            UpdateIndividualParticipantRequest request, PlaygroundPrincipal principal);

    List<IndividualParticipant> updateIndividualParticipants(
            List<UpdateIndividualParticipantRequest> requests, PlaygroundPrincipal principal);

    Optional<IndividualParticipant> deleteIndividualParticipant(Long id, PlaygroundPrincipal principal);

    List<IndividualParticipant> deleteIndividualParticipants(Set<Long> ids, PlaygroundPrincipal principal);

    Optional<TeamInstance> deleteTeamInstance(Long id, PlaygroundPrincipal principal);

    List<TeamInstance> deleteTeamInstances(Set<Long> ids, PlaygroundPrincipal principal);

    Window<TeamInstance> getTeamInstancesByGameId(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);

    Window<IndividualParticipant> getIndividualParticipantsByGameId(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);

    Map<Long, List<PlaygroundUser>> getRosterInTeamInstances(Set<Long> teamIds, PlaygroundPrincipal principal);

    TeamInstance addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    TeamInstance addUsersToTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    /**
     * Remove a user from a team instance. Operates directly on the join table to avoid
     * concurrency issues with loading the roster collection. Removing a user not on the
     * team is a no-op.
     *
     * @param teamInstanceId the team instance to remove the user from
     * @param userId the user to remove
     * @param principal the authenticated user
     * @return the updated team instance with roster eagerly loaded
     * @throws ResourceNotFoundException if the team instance does not exist
     */
    TeamInstance removeUserFromTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    TeamInstance removeUsersFromTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;
}

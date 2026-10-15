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
    /**
     * Get a team instance
     *
     * @param id
     * @param principal the user making the request
     * @return
     */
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

    /**
     * Adds a named, account-less guest to a team's {@code team_instance_guests}. Authorized as
     * {@code update} on the parent game (managers only). Guests do not count toward the team-size
     * cap, which governs registered roster members.
     */
    TeamInstance addGuestToTeamInstance(Long teamInstanceId, String displayName, PlaygroundPrincipal principal);

    /** Guests per team instance, keyed by team instance id (batch loader for {@code TeamInstance.guests}). */
    Map<Long, List<GuestParticipant>> getGuestsInTeamInstances(Set<Long> teamInstanceIds);

    /** Batch lookup for resolving guest-backed {@code IndividualParticipant.participant}. */
    List<GuestParticipant> getGuestParticipants(Set<Long> guestParticipantIds);

    TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal);

    List<TeamInstance> createTeamInstances(List<CreateTeamInstanceRequest> requests, PlaygroundPrincipal principal);

    /**
     * Save team instances
     * @param request
     * @param principal
     * @return
     */
    TeamInstance updateTeamInstance(UpdateTeamInstanceRequest request, PlaygroundPrincipal principal);

    /**
     * Save team instances
     * @param request
     * @param principal
     * @return
     */
    List<TeamInstance> updateTeamInstances(List<UpdateTeamInstanceRequest> request, PlaygroundPrincipal principal);

    /**
     * Update individual participant
     * @param request
     * @param principal
     * @return
     */
    IndividualParticipant updateIndividualParticipant(
            UpdateIndividualParticipantRequest request, PlaygroundPrincipal principal);

    /**
     * Update individual participants
     * @param requests
     * @param principal
     * @return
     */
    List<IndividualParticipant> updateIndividualParticipants(
            List<UpdateIndividualParticipantRequest> requests, PlaygroundPrincipal principal);

    Optional<IndividualParticipant> deleteIndividualParticipant(Long id, PlaygroundPrincipal principal);

    List<IndividualParticipant> deleteIndividualParticipants(Set<Long> ids, PlaygroundPrincipal principal);

    Optional<TeamInstance> deleteTeamInstance(Long id, PlaygroundPrincipal principal);

    List<TeamInstance> deleteTeamInstances(Set<Long> ids, PlaygroundPrincipal principal);

    /**
     * Get team instances by the game ID
     * @param gameId game id
     * @param scrollable information needed to scroll through team instances
     * @param principal the user making the request
     * @return map of game id to team instances in the game
     */
    Window<TeamInstance> getTeamInstancesByGameId(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     * Get team instances by the game ID
     * @param gameId game id
     * @param scrollable information needed to scroll through team instances
     * @param principal the user making the request
     * @return map of game id to team instances in the game
     */
    Window<IndividualParticipant> getIndividualParticipantsByGameId(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     * Get users in team instances (the roster)
     * @param teamIds team instance ids
     * @param principal the user making the request
     * @return map of team instance id to users in the team instance roster
     */
    Map<Long, List<PlaygroundUser>> getRosterInTeamInstances(Set<Long> teamIds, PlaygroundPrincipal principal);

    /**
     * Add a user to a team instance. Operates directly on the join table to avoid
     * concurrency issues with loading the roster collection. Idempotent — adding a
     * user already on the team is a no-op.
     *
     * @param teamInstanceId the team instance to add the user to
     * @param userId the user to add
     * @param principal the authenticated user
     * @return the updated team instance with roster eagerly loaded
     * @throws ResourceNotFoundException if the team instance does not exist
     */
    TeamInstance addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    /**
     * Add multiple users to a team instance. Operates directly on the join table to avoid
     * concurrency issues with loading the roster collection. Idempotent — users already
     * on the team are silently skipped.
     *
     * @param teamInstanceId the team instance to add users to
     * @param userIds the users to add
     * @param principal the authenticated user
     * @return the updated team instance with roster eagerly loaded
     * @throws ResourceNotFoundException if the team instance does not exist
     */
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

    /**
     * Remove multiple users from a team instance. Operates directly on the join table to avoid
     * concurrency issues with loading the roster collection. Users not on the team are
     * silently skipped.
     *
     * @param teamInstanceId the team instance to remove users from
     * @param userIds the users to remove
     * @param principal the authenticated user
     * @return the updated team instance with roster eagerly loaded
     * @throws ResourceNotFoundException if the team instance does not exist
     */
    TeamInstance removeUsersFromTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;
}

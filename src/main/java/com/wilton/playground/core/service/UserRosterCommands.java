package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import java.util.List;
import java.util.Set;

public interface UserRosterCommands {
    IndividualParticipant addIndividualParticipant(
            CreateIndividualParticipantRequest request, PlaygroundPrincipal principal);

    List<IndividualParticipant> addIndividualParticipants(
            Long gameId, Set<Long> userIds, PlaygroundPrincipal principal);

    TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal);

    List<TeamInstance> createTeamInstances(List<CreateTeamInstanceRequest> requests, PlaygroundPrincipal principal);

    TeamInstance updateTeamInstance(UpdateTeamInstanceRequest request, PlaygroundPrincipal principal);

    List<TeamInstance> updateTeamInstances(List<UpdateTeamInstanceRequest> requests, PlaygroundPrincipal principal);

    TeamInstance addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal);

    TeamInstance addUsersToTeamInstance(Long teamInstanceId, Set<Long> userIds, PlaygroundPrincipal principal);
}

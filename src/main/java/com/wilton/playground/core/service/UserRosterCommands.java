package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import java.util.List;

public interface UserRosterCommands {
    IndividualParticipant addIndividualParticipant(
            CreateIndividualParticipantRequest request, PlaygroundPrincipal principal);

    TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal);

    TeamInstance updateTeamInstance(UpdateTeamInstanceRequest request, PlaygroundPrincipal principal);

    List<TeamInstance> updateTeamInstances(List<UpdateTeamInstanceRequest> requests, PlaygroundPrincipal principal);

    TeamInstance addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal);
}

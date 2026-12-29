package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;

public interface UserRosterCommands {
    /**
     * Gives the side the athlete is on. An account that is there already, and a request that was made before, change
     * nothing.
     */
    GameSide addAthlete(AddAthleteRequest request, PlaygroundPrincipal principal);

    GameSide addIndividualParticipant(CreateIndividualParticipantRequest request, PlaygroundPrincipal principal);

    GameSide createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal);

    GameSide addUserToTeamInstance(Long teamInstanceId, Long userId, PlaygroundPrincipal principal);
}

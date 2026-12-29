package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.CreateSideRequest;

public interface UserRosterCommands {
    /**
     * Gives the side the athlete is on. An account that is there already, and a request that was made before, change
     * nothing.
     */
    GameSide addAthlete(AddAthleteRequest request, PlaygroundPrincipal principal);

    /** Gives the new side, or the one that the same request made before. */
    GameSide createSide(CreateSideRequest request, PlaygroundPrincipal principal);
}

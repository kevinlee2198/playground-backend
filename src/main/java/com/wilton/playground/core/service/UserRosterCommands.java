package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.AddSideRequest;

public interface UserRosterCommands {
    GameSide addAthlete(AddAthleteRequest request, PlaygroundPrincipal principal);

    GameSide addSide(AddSideRequest request, PlaygroundPrincipal principal);
}

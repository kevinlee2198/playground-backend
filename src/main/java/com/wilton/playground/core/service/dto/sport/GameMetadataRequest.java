package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.core.domain.ParticipationType;

public sealed interface GameMetadataRequest
        permits BasketballGameMetadataRequest,
                TennisGameMetadataRequest,
                FootballGameMetadataRequest,
                PickleballGameMetadataRequest,
                BaseballGameMetadataRequest,
                VolleyballGameMetadataRequest {

    ParticipationType getParticipationType();

    Integer getMaxTeamSize();
}

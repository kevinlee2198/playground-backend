package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.core.domain.ParticipationType;
import java.util.Optional;

/**
 * Sealed interface for sport-specific game metadata requests.
 * Used for both creating and updating game metadata.
 */
public sealed interface GameMetadataRequest
        permits BasketballGameMetadataRequest,
                TennisGameMetadataRequest,
                FootballGameMetadataRequest,
                PickleballGameMetadataRequest,
                BaseballGameMetadataRequest,
                VolleyballGameMetadataRequest {

    ParticipationType getParticipationType();

    Optional<Integer> getMaxTeamSize();
}

package com.wilton.playground.core.domain.sport;

import com.wilton.playground.common.core.ParticipationType;
import java.util.Optional;

/**
 * Sealed interface for sport-specific game metadata entities.
 * Each sport gets its own metadata table with sport-specific fields.
 */
public sealed interface GameMetadataEntity
        permits BasketballGameMetadata,
                TennisGameMetadata,
                FootballGameMetadata,
                PickleballGameMetadata,
                BaseballGameMetadata,
                VolleyballGameMetadata {

    Long getId();

    ParticipationType getParticipationType();

    Optional<Integer> getMaxTeamSize();
}

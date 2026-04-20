package com.wilton.playground.core.domain.sport;

import com.wilton.playground.core.domain.ParticipationType;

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

    Integer getMaxTeamSize();
}

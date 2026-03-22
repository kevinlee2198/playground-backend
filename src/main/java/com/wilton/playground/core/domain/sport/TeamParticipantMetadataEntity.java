package com.wilton.playground.core.domain.sport;

import com.wilton.playground.core.domain.TeamInstance;

/**
 * Sealed interface for team participant metadata entities.
 * Each sport gets its own team metadata table.
 */
public sealed interface TeamParticipantMetadataEntity extends ParticipantMetadataEntity
        permits BaseballTeamMetadata,
                BasketballTeamMetadata,
                TennisTeamMetadata,
                FootballTeamMetadata,
                PickleballTeamMetadata,
                VolleyballTeamMetadata {

    TeamInstance getTeamInstance();
}

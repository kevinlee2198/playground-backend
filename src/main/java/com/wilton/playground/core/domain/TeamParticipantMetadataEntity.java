package com.wilton.playground.core.domain;

/**
 * Sealed interface for team participant metadata entities.
 * Each sport gets its own team metadata table.
 */
public sealed interface TeamParticipantMetadataEntity extends ParticipantMetadataEntity
        permits BaseballTeamMetadata,
                BasketballTeamMetadata,
                TennisTeamMetadata,
                FootballTeamMetadata,
                PickleballTeamMetadata {

    TeamInstance getTeamInstance();
}

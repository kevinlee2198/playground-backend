package com.wilton.playground.core.domain;

/**
 * Sealed interface for individual participant metadata entities.
 * Each sport gets its own individual metadata table.
 */
public sealed interface IndividualParticipantMetadataEntity extends ParticipantMetadataEntity
        permits BaseballIndividualMetadata,
                BasketballIndividualMetadata,
                TennisIndividualMetadata,
                FootballIndividualMetadata,
                PickleballIndividualMetadata {

    IndividualParticipant getIndividualParticipant();
}

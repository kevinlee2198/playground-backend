package com.wilton.playground.core.domain.sport;

import com.wilton.playground.core.domain.IndividualParticipant;

/**
 * Sealed interface for individual participant metadata entities.
 * Each sport gets its own individual metadata table.
 */
public sealed interface IndividualParticipantMetadataEntity extends ParticipantMetadataEntity
        permits BasketballIndividualMetadata, TennisIndividualMetadata, PickleballIndividualMetadata {

    IndividualParticipant getIndividualParticipant();
}

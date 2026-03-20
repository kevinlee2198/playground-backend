package com.wilton.playground.core.domain.sport;

/**
 * Common interface for all participant metadata entities.
 */
public sealed interface ParticipantMetadataEntity
        permits TeamParticipantMetadataEntity, IndividualParticipantMetadataEntity {

    Long getId();
}

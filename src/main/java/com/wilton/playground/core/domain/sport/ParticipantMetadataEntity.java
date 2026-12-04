package com.wilton.playground.core.domain.sport;

public sealed interface ParticipantMetadataEntity
        permits TeamParticipantMetadataEntity, IndividualParticipantMetadataEntity {

    Long getId();
}

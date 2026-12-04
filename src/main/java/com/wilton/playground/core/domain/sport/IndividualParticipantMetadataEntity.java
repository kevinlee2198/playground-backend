package com.wilton.playground.core.domain.sport;

import com.wilton.playground.core.domain.IndividualParticipant;

public sealed interface IndividualParticipantMetadataEntity extends ParticipantMetadataEntity
        permits BasketballIndividualMetadata, TennisIndividualMetadata, PickleballIndividualMetadata {

    IndividualParticipant getIndividualParticipant();
}

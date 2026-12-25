package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;

record ParticipationRule(ParticipationType type, Integer maxTeamSize) {

    static ParticipationRule of(GameMetadataRequest metadata) {
        return new ParticipationRule(metadata.getParticipationType(), metadata.getMaxTeamSize());
    }

    static ParticipationRule of(GameMetadataEntity metadata) {
        return new ParticipationRule(metadata.getParticipationType(), metadata.getMaxTeamSize());
    }

    boolean allowsTeamOf(long players) {
        return maxTeamSize == null || players <= maxTeamSize;
    }
}

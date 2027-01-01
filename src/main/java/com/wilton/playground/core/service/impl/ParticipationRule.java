package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;

record ParticipationRule(ParticipationType type, Integer maxTeamSize) {

    private static final int SIDES = 2;

    static ParticipationRule of(GameMetadataRequest metadata) {
        return new ParticipationRule(metadata.getParticipationType(), metadata.getMaxTeamSize());
    }

    static ParticipationRule of(GameMetadataEntity metadata) {
        return new ParticipationRule(metadata.getParticipationType(), metadata.getMaxTeamSize());
    }

    boolean isSingles() {
        return type == ParticipationType.INDIVIDUAL;
    }

    boolean allowsTeamOf(long athletes) {
        return isSingles() ? athletes <= 1 : maxTeamSize == null || athletes <= maxTeamSize;
    }

    boolean givesASideEach(Integer places) {
        return places != null && addsASideEach(places);
    }

    boolean addsASideEach(Integer places) {
        return isSingles() && (places == null || places == SIDES);
    }

    static boolean allowsSidesOf(long sides) {
        return sides <= SIDES;
    }
}

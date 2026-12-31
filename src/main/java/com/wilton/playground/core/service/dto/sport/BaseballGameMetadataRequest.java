package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.ParticipationType;

public record BaseballGameMetadataRequest(Integer innings) implements GameMetadataRequest {

    @Override
    public SportType sportType() {
        return SportType.BASEBALL;
    }

    @Override
    public Enum<?> format() {
        return null;
    }

    @Override
    public ParticipationType getParticipationType() {
        return ParticipationType.TEAM;
    }

    @Override
    public Integer getMaxTeamSize() {
        return null;
    }
}

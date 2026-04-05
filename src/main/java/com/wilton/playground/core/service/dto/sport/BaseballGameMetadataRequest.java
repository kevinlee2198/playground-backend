package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.core.domain.ParticipationType;
import java.util.Optional;

public record BaseballGameMetadataRequest(Integer innings) implements GameMetadataRequest {

    @Override
    public ParticipationType getParticipationType() {
        return ParticipationType.TEAM;
    }

    @Override
    public Optional<Integer> getMaxTeamSize() {
        return Optional.empty();
    }
}

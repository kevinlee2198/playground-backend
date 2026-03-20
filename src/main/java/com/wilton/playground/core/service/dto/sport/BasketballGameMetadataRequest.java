package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.common.core.ParticipationType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import java.util.Optional;

public record BasketballGameMetadataRequest(BasketballFormat format, Integer periods) implements GameMetadataRequest {

    @Override
    public ParticipationType getParticipationType() {
        return format.getParticipationType();
    }

    @Override
    public Optional<Integer> getMaxTeamSize() {
        return format.getMaxTeamSize();
    }
}

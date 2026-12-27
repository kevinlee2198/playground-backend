package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.BasketballFormat;

public record BasketballGameMetadataRequest(BasketballFormat format, Integer periods) implements GameMetadataRequest {

    @Override
    public SportType sportType() {
        return SportType.BASKETBALL;
    }

    @Override
    public ParticipationType getParticipationType() {
        return format.getParticipationType();
    }

    @Override
    public Integer getMaxTeamSize() {
        return format.getMaxTeamSize();
    }
}

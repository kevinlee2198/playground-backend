package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;

public record PickleballGameMetadataRequest(
        PickleballFormat format,
        Integer bestOf,
        Integer pointsPerGame,
        Boolean winByTwo,
        PickleballScoringType scoringType)
        implements GameMetadataRequest {

    @Override
    public SportType sportType() {
        return SportType.PICKLEBALL;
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

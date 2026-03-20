package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.common.core.ParticipationType;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import java.util.Optional;

public record PickleballGameMetadataRequest(
        PickleballFormat format,
        Integer bestOf,
        Integer pointsPerGame,
        Boolean winByTwo,
        PickleballScoringType scoringType)
        implements GameMetadataRequest {

    @Override
    public ParticipationType getParticipationType() {
        return format.getParticipationType();
    }

    @Override
    public Optional<Integer> getMaxTeamSize() {
        return format.getMaxTeamSize();
    }
}

package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.VolleyballFormat;

public record VolleyballGameMetadataRequest(
        VolleyballFormat format, Integer bestOf, Integer pointsPerSet, Integer pointsPerFinalSet, Boolean winByTwo)
        implements GameMetadataRequest {

    @Override
    public SportType sportType() {
        return SportType.VOLLEYBALL;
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

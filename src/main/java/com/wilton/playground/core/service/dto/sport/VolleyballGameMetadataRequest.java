package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.VolleyballFormat;

public record VolleyballGameMetadataRequest(
        VolleyballFormat format, Integer bestOf, Integer pointsPerSet, Integer pointsPerFinalSet, Boolean winByTwo)
        implements GameMetadataRequest {

    @Override
    public ParticipationType getParticipationType() {
        return format.getParticipationType();
    }

    @Override
    public Integer getMaxTeamSize() {
        return format.getMaxTeamSize();
    }
}

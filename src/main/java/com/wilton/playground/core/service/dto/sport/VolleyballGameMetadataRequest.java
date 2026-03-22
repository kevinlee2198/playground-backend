package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.common.core.ParticipationType;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import java.util.Optional;

public record VolleyballGameMetadataRequest(
        VolleyballFormat format, Integer bestOf, Integer pointsPerSet, Integer pointsPerFinalSet, Boolean winByTwo)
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

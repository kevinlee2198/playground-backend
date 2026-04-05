package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.TennisFormat;
import java.util.Optional;

public record TennisGameMetadataRequest(TennisFormat format, Integer bestOf, Boolean tiebreakFinalSet)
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

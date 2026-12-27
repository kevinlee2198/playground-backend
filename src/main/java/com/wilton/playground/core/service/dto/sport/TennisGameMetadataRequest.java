package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.TennisFormat;

public record TennisGameMetadataRequest(TennisFormat format, Integer bestOf, Boolean tiebreakFinalSet)
        implements GameMetadataRequest {

    @Override
    public SportType sportType() {
        return SportType.TENNIS;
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

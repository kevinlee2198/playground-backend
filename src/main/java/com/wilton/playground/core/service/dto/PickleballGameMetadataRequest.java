package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.core.domain.PickleballScoringType;

public record PickleballGameMetadataRequest(
        SportType.SportSubtype subtype,
        Integer bestOf,
        Integer pointsPerGame,
        Boolean winByTwo,
        PickleballScoringType scoringType)
        implements GameMetadataRequest {

    @Override
    public SportType.SportSubtype getSubtype() {
        return subtype;
    }
}

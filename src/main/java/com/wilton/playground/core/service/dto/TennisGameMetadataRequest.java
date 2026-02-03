package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.SportType;

public record TennisGameMetadataRequest(SportType.SportSubtype subtype, Integer bestOf, Boolean tiebreakFinalSet)
        implements GameMetadataRequest {

    @Override
    public SportType.SportSubtype getSubtype() {
        return subtype;
    }
}

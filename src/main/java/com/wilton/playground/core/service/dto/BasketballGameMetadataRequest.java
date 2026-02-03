package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.SportType;

public record BasketballGameMetadataRequest(SportType.SportSubtype subtype, Integer periods)
        implements GameMetadataRequest {

    @Override
    public SportType.SportSubtype getSubtype() {
        return subtype;
    }
}

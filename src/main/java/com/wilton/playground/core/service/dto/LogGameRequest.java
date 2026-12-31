package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.util.List;
import java.util.UUID;

public record LogGameRequest(
        UUID requestId,
        GameMetadataRequest metadata,
        GameStart start,
        List<LogGameSideRequest> sides,
        String description,
        Place place,
        GameVisibility visibility,
        Long groupId) {

    public LogGameRequest withPlace(Place newPlace) {
        return new LogGameRequest(requestId, metadata, start, sides, description, newPlace, visibility, groupId);
    }
}

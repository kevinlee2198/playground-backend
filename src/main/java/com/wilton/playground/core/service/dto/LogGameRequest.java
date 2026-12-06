package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.util.List;
import java.util.UUID;

public record LogGameRequest(
        UUID requestId,
        SportType sportType,
        GameMetadataRequest metadata,
        GameStart start,
        List<LogGameSideRequest> sides,
        String description,
        Location location,
        GameVisibility visibility) {}

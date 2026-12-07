package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.controller.dto.sport.ParticipantMetadataInputGraphQLDto;
import java.util.List;

public record LogGameSideRequest(
        String name, List<GamePlayerRequest> players, ParticipantMetadataInputGraphQLDto score) {}

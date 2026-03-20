package com.wilton.playground.core.controller.dto.sport.basketball;

import jakarta.validation.constraints.NotNull;

public record BasketballParticipantMetadataInputGraphQLDto(
        @NotNull Integer score) {}

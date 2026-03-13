package com.wilton.playground.core.controller.dto.sport;

import jakarta.validation.constraints.NotNull;

public record FootballParticipantMetadataInputGraphQLDto(
        @NotNull Integer score) {}

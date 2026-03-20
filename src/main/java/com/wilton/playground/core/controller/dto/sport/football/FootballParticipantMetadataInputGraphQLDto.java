package com.wilton.playground.core.controller.dto.sport.football;

import jakarta.validation.constraints.NotNull;

public record FootballParticipantMetadataInputGraphQLDto(
        @NotNull Integer score) {}

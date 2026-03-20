package com.wilton.playground.core.controller.dto.sport.baseball;

import jakarta.validation.constraints.NotNull;

public record BaseballParticipantMetadataInputGraphQLDto(
        @NotNull Integer score) {}

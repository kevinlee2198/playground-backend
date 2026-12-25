package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.controller.dto.sport.ParticipantMetadataInputGraphQLDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record LogGameSideInputGraphQLDto(
        String name,
        @NotNull @Size(max = 50) List<GamePlayerInputGraphQLDto> players,
        @Valid ParticipantMetadataInputGraphQLDto score) {}

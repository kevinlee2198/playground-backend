package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.HasPlaceInput;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.StatEntryMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.UUID;

public record CreateGameInputGraphQLDto(
        @NotNull UUID requestId,
        @NotNull GameSportInputGraphQLDto sport,
        @NotNull LocalDateTime localStart,
        @NotBlank @Size(max = 64) String timeZone,
        String description,
        @Valid PlaceInputGraphQLDto place,
        @Size(max = 50) String court,
        GameVisibility visibility,
        StatEntryMode statEntryMode,
        Integer places,
        Long groupId)
        implements HasPlaceInput {}

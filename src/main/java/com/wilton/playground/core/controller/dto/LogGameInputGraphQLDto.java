package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.HasPlaceInput;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.common.shared.GameVisibility;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public record LogGameInputGraphQLDto(
        @NotNull @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        String requestId,

        @NotNull GameSportInputGraphQLDto sport,
        @NotNull @Valid GameStartInputGraphQLDto start,
        @NotNull @Size(min = 2, max = 2) List<@Valid LogGameSideInputGraphQLDto> sides,
        String description,
        @Valid PlaceInputGraphQLDto place,
        @Size(max = 50) String court,
        @NotNull GameVisibility visibility,
        Long groupId)
        implements HasPlaceInput {}

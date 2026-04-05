package com.wilton.playground.core.controller.dto.sport.baseball;

import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.StatEntryMode;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record CreateBaseballGameInputGraphQLDto(
        @NotNull Instant startDate,
        String description,
        @NotNull CreateBaseballGameMetadataInputGraphQLDto metadata,
        LocationInputGraphQLDto location,
        GameVisibility visibility,
        StatEntryMode statEntryMode) {}

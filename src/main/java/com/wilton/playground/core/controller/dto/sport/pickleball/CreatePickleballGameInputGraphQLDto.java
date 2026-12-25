package com.wilton.playground.core.controller.dto.sport.pickleball;

import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.StatEntryMode;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

public record CreatePickleballGameInputGraphQLDto(
        @NotNull UUID requestId,
        @NotNull Instant startDate,
        String description,
        @NotNull CreatePickleballGameMetadataInputGraphQLDto metadata,
        LocationInputGraphQLDto location,
        GameVisibility visibility,
        StatEntryMode statEntryMode) {}

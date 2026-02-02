package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record CreateBasketballGameInputGraphQLDto(
        @NotNull Instant startDate,
        @NotNull CreateBasketballGameMetadataInputGraphQLDto metadata,
        LocationInputGraphQLDto location) {}

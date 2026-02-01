package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import com.wilton.playground.common.core.SportType.SportSubtype;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record CreateBasketballGameInputGraphQLDto(
        @NotNull Instant startDate, @NotNull SportSubtype subtype, LocationInputGraphQLDto location) {}

package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateGameInputGraphQLDto(
        @NotNull Long id, ArgumentValue<Instant> startDate, ArgumentValue<LocationInputGraphQLDto> location) {}

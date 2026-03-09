package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.core.controller.dto.sport.GameMetadataInputGraphQLDto;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateGameInputGraphQLDto(
        @NotNull Long id,
        ArgumentValue<String> description,
        ArgumentValue<Instant> startDate,
        ArgumentValue<LocationInputGraphQLDto> location,
        ArgumentValue<GameMetadataInputGraphQLDto> metadata,
        ArgumentValue<GameVisibility> visibility,
        ArgumentValue<StatEntryMode> statEntryMode) {}

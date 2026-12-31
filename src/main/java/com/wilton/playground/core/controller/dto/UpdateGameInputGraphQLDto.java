package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.controller.dto.sport.GameMetadataInputGraphQLDto;
import com.wilton.playground.core.domain.GameKind;
import com.wilton.playground.core.domain.StatEntryMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateGameInputGraphQLDto(
        @NotNull Long id,
        ArgumentValue<String> description,
        ArgumentValue<LocalDateTime> localStart,
        ArgumentValue<@Valid PlaceInputGraphQLDto> place,
        ArgumentValue<@Size(max = 50) String> court,
        ArgumentValue<GameMetadataInputGraphQLDto> metadata,
        ArgumentValue<GameVisibility> visibility,
        ArgumentValue<StatEntryMode> statEntryMode,
        ArgumentValue<Integer> places,
        ArgumentValue<GameKind> kind,
        ArgumentValue<Long> groupId) {}

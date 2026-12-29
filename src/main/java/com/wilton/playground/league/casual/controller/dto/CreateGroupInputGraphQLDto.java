package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.casual.domain.GroupVisibility;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record CreateGroupInputGraphQLDto(
        @NotNull UUID requestId,
        String name,
        SportType sportType,
        String sportSubtype,
        String description,
        GroupVisibility visibility,
        String timezone) {}

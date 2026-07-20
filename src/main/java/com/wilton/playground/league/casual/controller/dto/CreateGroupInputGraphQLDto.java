package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.casual.domain.GroupVisibility;

public record CreateGroupInputGraphQLDto(
        String name,
        SportType sportType,
        String sportSubtype,
        String description,
        GroupVisibility visibility,
        String timezone,
        Long logoResourceId) {}

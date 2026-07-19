package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.casual.domain.GroupVisibility;

public record CreateGroupRequest(
        String name,
        SportType sportType,
        String sportSubtype,
        String description,
        GroupVisibility visibility,
        String timezone,
        Long logoResourceId) {}

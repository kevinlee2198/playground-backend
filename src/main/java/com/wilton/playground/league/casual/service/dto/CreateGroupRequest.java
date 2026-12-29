package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.casual.domain.GroupVisibility;
import java.util.UUID;

public record CreateGroupRequest(
        UUID requestId,
        String name,
        SportType sportType,
        String sportSubtype,
        String description,
        GroupVisibility visibility,
        String timezone) {}

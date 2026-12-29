package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.common.shared.SportType;
import java.util.UUID;

public record CreateGroupRequest(
        UUID requestId, String name, SportType sportType, String sportSubtype, String description, String timezone) {}

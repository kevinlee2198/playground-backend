package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import java.util.Set;

public record CreateTeamInstanceRequestGraphQLDto(
        @NotBlank String name, String description, Set<Long> playerIds, Map<String, Object> attributes) {}

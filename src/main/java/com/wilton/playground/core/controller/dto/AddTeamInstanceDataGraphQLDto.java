package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.Set;

public record AddTeamInstanceDataGraphQLDto(@NotBlank String name, String description, Set<Long> playerIds) {}

package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.Map;
import java.util.Set;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateTeamInstanceRequestGraphQLDto(
        @NotNull Long id,
        ArgumentValue<String> name,
        ArgumentValue<String> description,
        ArgumentValue<Set<Long>> playerIds,
        ArgumentValue<Map<String, Object>> attributes) {}

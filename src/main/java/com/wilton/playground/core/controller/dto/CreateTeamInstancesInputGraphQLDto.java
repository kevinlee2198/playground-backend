package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public record CreateTeamInstancesInputGraphQLDto(
        @NotNull Long gameId, @NotEmpty List<CreateTeamInstanceRequestGraphQLDto> teamInstances) {}

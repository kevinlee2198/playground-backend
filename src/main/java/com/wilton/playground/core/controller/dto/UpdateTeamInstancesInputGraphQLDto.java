package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public record UpdateTeamInstancesInputGraphQLDto(
        @NotNull Long gameId, @NotEmpty List<UpdateTeamInstanceRequestGraphQLDto> teamInstances) {}
